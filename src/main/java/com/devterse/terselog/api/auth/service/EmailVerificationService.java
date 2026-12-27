package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository.VerificationTokenOwner;
import com.devterse.terselog.api.auth.repository.OneTimeTokens;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.common.web.ClientIp;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserJoinedEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Executor;

/**
 * 가입 이메일 인증. 이메일 소유를 확인하기 전에는 로그인할 수 없다(AuthService.login, 403 a022).
 * 남의 이메일·없는 이메일로 가입해 그 주소로 비밀번호 재설정 메일이 가는 것을 막는다.
 * <ol>
 *   <li>발송: 가입(UserJoinedEvent)·이메일 변경 트랜잭션이 커밋된 뒤 토큰 발급과 메일 발송을 비동기로 한다(롤백되면 보내지 않는다).</li>
 *   <li>재발송: 이메일을 받아 인증이 필요한 활성 회원이면 메일을 보낸다. 가입 여부와 관계없이 같은 응답을 주고, IP·이메일별로 요청 수를 제한한다.</li>
 *   <li>확인: 메일의 토큰으로 인증 처리한다. 발급 뒤 이메일을 바꿨으면 쓸 수 없다.</li>
 * </ol>
 * {@code app.email-verification.required=false}면 가입 즉시 인증된 것으로 보고 메일을 보내지 않는다.
 * <p>
 * 한계: 남이 내 이메일로 먼저 가입하면(인증 전) 같은 이메일로 가입할 수 없다. 이때는 비밀번호 재설정으로 그 계정을 가져올 수 있다
 * (재설정 메일 확인도 이메일 인증으로 본다, PasswordResetService.confirm).
 */
@Slf4j
@Service
public class EmailVerificationService {

    private final UserRepository userRepository;
    private final EmailVerificationTokenRepository tokenRepository;
    private final AuthMailer mailer;
    private final EmailVerificationProperties properties;
    private final RateLimiter rateLimiter;
    private final MailRequestRateLimiter mailRequestRateLimiter;
    // Redis 호출이 있는 메서드(confirm)에서 DB 작업만 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;
    // 커밋 후 토큰 발급(Redis)을 요청 스레드 밖에서 한다(Boot가 구성하는 실행기, @Async 메일 발송과 같은 실행기)
    private final Executor taskExecutor;

    // @Qualifier를 생성자 인자에 붙이려고 생성자를 직접 쓴다(lombok.config에 copyableAnnotations 설정이 없다)
    public EmailVerificationService(UserRepository userRepository, EmailVerificationTokenRepository tokenRepository,
                                    AuthMailer mailer, EmailVerificationProperties properties,
                                    RateLimiter rateLimiter, MailRequestRateLimiter mailRequestRateLimiter,
                                    TransactionOperations transaction,
                                    @Qualifier("applicationTaskExecutor") Executor taskExecutor) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.mailer = mailer;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.mailRequestRateLimiter = mailRequestRateLimiter;
        this.transaction = transaction;
        this.taskExecutor = taskExecutor;
    }

    /** 가입 트랜잭션 안에서 받는다. 인증을 요구하면 커밋 후 메일을, 요구하지 않으면 바로 인증 처리한다 */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onUserJoined(UserJoinedEvent event) {
        if (!properties.required()) {
            userRepository.findById(event.userId()).ifPresent(User::verifyEmail);
            return;
        }
        sendAfterCommit(event.userId(), event.email());
    }

    /** 이메일 변경 전에 트랜잭션 밖에서 부른다(Redis). 하루 메일 한도를 넘으면 429(a026). 인증을 요구하지 않으면 메일이 없어 세지 않는다 */
    public void checkEmailChangeAllowed(String clientIp) {
        if (properties.required() && !mailRequestRateLimiter.tryAcquire(clientIp)) {
            throw AuthException.emailVerificationRateLimited();
        }
    }

    /**
     * 이메일을 바꾼 트랜잭션 안에서 부른다(CredentialService.changeAccount, 엔티티는 이미 미인증 상태).
     * 인증을 요구하면 커밋 후 새 주소로 메일을, 요구하지 않으면 바로 인증 처리한다(가입과 같은 기준).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onEmailChanged(User user) {
        if (!properties.required()) {
            user.verifyEmail();
            return;
        }
        sendAfterCommit(user.getId(), user.getEmail());
    }

    // 커밋 후 발송이 실패해도 요청은 성공으로 끝난다(회원은 재발송을 요청할 수 있다). 롤백되면 보내지 않는다.
    // afterCommit은 트랜잭션이 DB 연결을 아직 놓기 전에 실행되므로(Hibernate 연결 해제 모드 HOLD), 여기서 Redis를 직접 부르면
    // Redis 장애 때 공개 API(가입)가 타임아웃 동안 연결을 쥔다. 토큰 발급은 실행기로 넘기고 바로 돌아온다
    private void sendAfterCommit(Long userId, String email) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    taskExecutor.execute(() -> issueAndSend(userId, email));
                } catch (RuntimeException e) {   // 실행기 거부 등. 커밋된 요청을 실패시키지 않는다
                    log.error("이메일 인증 메일 발송 예약 실패: userId={}, 원인={}", userId, e.getClass().getSimpleName());
                }
            }
        });
    }

    // 트랜잭션을 걸지 않는다: 횟수 제한·토큰 발급(Redis)을 DB 연결 없이 한다. 회원 조회는 리포지토리 호출 한 번이고,
    // 엔티티는 id·email·emailVerified(기본 컬럼)만 읽는다
    public void resend(String email, String clientIp) {
        if (!properties.required()) {
            return;   // 인증을 요구하지 않으면 보낼 메일이 없다(모든 회원이 인증 상태)
        }
        // 설정이 없으면 이메일과 관계없이 같은 503이라 가입 여부는 드러나지 않는다
        if (!mailer.isEmailVerificationAvailable()) {
            throw AuthException.emailVerificationUnavailable();
        }
        String emailHash = OneTimeTokens.emailHash(email);
        String ip = ClientIp.normalize(clientIp);
        if (!rateLimiter.tryAcquire(AuthConstants.RATE_EMAIL_VERIFICATION_IP_PREFIX + ip, properties.ipRequestLimit(), properties.requestWindow())
                || !rateLimiter.tryAcquire(AuthConstants.RATE_EMAIL_VERIFICATION_EMAIL_PREFIX + emailHash,
                properties.emailRequestLimit(), properties.requestWindow())
                || !mailRequestRateLimiter.tryAcquire(clientIp)) {
            throw AuthException.emailVerificationRateLimited();
        }
        // DB는 악센트 등을 무시하고 비교해(collation) 입력과 다른 주소의 회원도 찾는다. 그대로 보내면 글자만 바꾼 주소마다
        // 횟수 제한 키가 달라져 한 회원에게 한도보다 많이 보낼 수 있으므로, 제한 키와 같은 기준으로 같은 이메일일 때만 보낸다
        userRepository.findByEmailAndDeletedFalse(email.strip())
                .filter(user -> OneTimeTokens.emailHash(user.getEmail()).equals(emailHash))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> issueAndSend(user.getId(), user.getEmail()));
    }

    // 토큰 소비(Redis)는 트랜잭션 밖에서 먼저 하고, 회원 확인·인증 처리만 트랜잭션으로 감싼다
    public void confirm(String token) {
        VerificationTokenOwner owner = tokenRepository.consume(token).orElseThrow(AuthException::emailVerificationTokenInvalid);
        transaction.executeWithoutResult(status -> {
            User user = userRepository.findByIdAndDeletedFalse(owner.userId()).orElseThrow(AuthException::emailVerificationTokenInvalid);
            // 발급 뒤 이메일을 바꿨으면 옛 주소로 간 링크로 새 주소를 인증하지 못하게 한다
            if (!owner.issuedFor(user.getEmail())) {
                throw AuthException.emailVerificationTokenInvalid();
            }
            user.verifyEmail();
            log.info("이메일 인증: userId={}", user.getId());
        });
    }

    // 커밋 후(실행기 스레드)·재발송에서 부른다. 메일 설정이 없거나 Redis 오류여도 호출한 요청은 실패시키지 않는다
    private void issueAndSend(Long userId, String email) {
        if (!mailer.isEmailVerificationAvailable()) {
            log.warn("메일 설정이 없어 이메일 인증 메일을 보내지 않음: userId={}", userId);
            return;
        }
        try {
            String token = tokenRepository.issue(userId, email, properties.tokenTtl());
            mailer.sendEmailVerification(userId, email, token);   // 비동기
        } catch (RuntimeException e) {
            log.error("이메일 인증 토큰 발급 실패: userId={}, 원인={}", userId, e.getClass().getSimpleName());
        }
    }
}
