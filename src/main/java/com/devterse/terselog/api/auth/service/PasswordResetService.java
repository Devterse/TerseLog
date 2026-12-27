package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.PasswordResetConfirm;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.OneTimeTokens;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository.ResetTokenOwner;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.common.web.ClientIp;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;


/**
 * 비밀번호 재설정(비밀번호를 잊은 회원). 자격 증명 관리라 auth에 둔다.
 * <ol>
 *   <li>요청: 이메일을 받아 가입된 활성 회원이면 재설정 토큰을 만들고 메일을 보낸다. 가입 여부와 관계없이 같은 응답을 준다(계정 존재 노출 방지).
 *       같은 IP·같은 이메일의 요청 수를 고정 창으로 제한한다(메일 폭탄·대량 조회 방지).</li>
 *   <li>확인: 메일의 토큰과 새 비밀번호를 받아 비밀번호를 바꾸고, 비밀번호 변경과 같이 모든 세션을 끊는다.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetTokenRepository tokenRepository;
    private final AuthMailer mailer;
    private final PasswordResetProperties properties;
    private final RateLimiter rateLimiter;
    private final MailRequestRateLimiter mailRequestRateLimiter;
    private final SessionRevocationService sessionRevocationService;
    private final AttemptLimitRepository attemptLimitRepository;
    // Redis 호출이 있는 메서드(confirm)에서 DB 작업만 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;

    // 트랜잭션을 걸지 않는다: 횟수 제한·토큰 발급(Redis)을 DB 연결 없이 한다. 회원 조회는 리포지토리 호출 한 번이고,
    // 엔티티는 id·email·tokenVersion(기본 컬럼)만 읽는다
    public void request(String email, String clientIp) {
        // 설정이 없으면 이메일과 관계없이 같은 503이라 가입 여부는 드러나지 않는다
        if (!mailer.isPasswordResetAvailable()) {
            throw AuthException.passwordResetUnavailable();
        }
        String emailHash = OneTimeTokens.emailHash(email);
        String ip = ClientIp.normalize(clientIp);
        if (!rateLimiter.tryAcquire(AuthConstants.RATE_PASSWORD_RESET_IP_PREFIX + ip, properties.ipRequestLimit(), properties.requestWindow())
                || !rateLimiter.tryAcquire(AuthConstants.RATE_PASSWORD_RESET_EMAIL_PREFIX + emailHash,
                properties.emailRequestLimit(), properties.requestWindow())
                || !mailRequestRateLimiter.tryAcquire(clientIp)) {
            throw AuthException.passwordResetRateLimited();
        }
        // DB는 악센트 등을 무시하고 비교해(collation) 입력과 다른 주소의 회원도 찾는다. 그대로 보내면 글자만 바꾼 주소마다
        // 횟수 제한 키가 달라져 한 회원에게 한도보다 많이 보낼 수 있으므로, 제한 키와 같은 기준으로 같은 이메일일 때만 보낸다
        userRepository.findByEmailAndDeletedFalse(email.strip())
                .filter(user -> OneTimeTokens.emailHash(user.getEmail()).equals(emailHash))
                .ifPresent(this::issueAndSend);
    }

    /**
     * 토큰을 저장하고 메일을 보낸다. Redis 장애로 저장에 실패하면 메일을 보내지 않고 정상 반환한다
     * (500을 주면 가입된 이메일만 응답이 달라져 가입 여부가 드러난다). Redis 접근 실패만 잡고 그 밖의 예외는 전파한다.
     */
    private void issueAndSend(User user) {
        String token;
        try {
            token = tokenRepository.issue(user.getId(), user.getTokenVersion(), user.getEmail(), properties.tokenTtl());
        } catch (DataAccessException e) {
            log.warn("비밀번호 재설정 토큰 발급 실패로 메일을 보내지 않음: userId={}, 원인={}", user.getId(), e.getClass().getName(), e);
            return;
        }
        mailer.sendPasswordReset(user.getId(), user.getEmail(), token);   // 비동기(응답 시간으로 가입 여부가 드러나지 않게)
    }

    // 토큰 소비(Redis)와 bcrypt 해시는 트랜잭션 밖에서 먼저 하고, 회원 확인·변경과 커밋 후 작업 등록만 트랜잭션으로 감싼다
    public void confirm(PasswordResetConfirm request) {
        ResetTokenOwner owner = tokenRepository.consume(request.getToken()).orElseThrow(AuthException::passwordResetTokenInvalid);
        String encodedPassword = passwordEncoder.encode(request.getNewPassword());
        transaction.executeWithoutResult(status -> {
            User user = userRepository.findByIdAndDeletedFalse(owner.userId()).orElseThrow(AuthException::passwordResetTokenInvalid);
            // 발급 뒤 비밀번호 변경·재설정·모든 기기 로그아웃 등으로 버전이 바뀌었으면 쓸 수 없다
            // 발급 뒤 이메일을 바꿨으면 옛 주소로 간 링크는 쓸 수 없다(계정 변경은 tokenVersion을 올리지 않으므로 따로 확인한다).
            // 안 막으면 확인하지 않은 새 이메일이 인증되고, 이메일을 바꾼 뒤에도 옛 메일함의 링크로 계정을 가져갈 수 있다.
            // 응답은 다른 무효 토큰과 같은 a018이다(이유를 드러내지 않음)
            if (user.getTokenVersion() != owner.tokenVersion() || !owner.issuedFor(user.getEmail())) {
                throw AuthException.passwordResetTokenInvalid();
            }
            user.changePassword(encodedPassword);
            user.verifyEmail();   // 메일 링크를 열었으니 이메일 소유가 확인됐다(남이 내 이메일로 먼저 가입한 계정도 이렇게 되찾는다)
            // 비밀번호 변경과 같이 기존 세션을 모두 끊는다(Access는 버전 불일치, Refresh는 커밋 후 일괄 삭제)
            user.increaseTokenVersion();
            sessionRevocationService.deleteRefreshTokensAfterCommit(user.getId());
            resetPasswordChangeAttemptsAfterCommit(user.getId());
            log.info("비밀번호 재설정: userId={}", user.getId());
        });
    }

    /**
     * 현재 비밀번호를 몰라 잠겼던 비밀번호·계정 변경 시도 기록을 커밋 후에 푼다(롤백되면 풀지 않는다). confirm의 트랜잭션 안에서 부른다.
     * 초기화에 실패해도(Redis 접근 실패) 재설정은 이미 커밋됐으므로 요청을 실패시키지 않는다. 잠금은 TTL로 풀린다.
     */
    private void resetPasswordChangeAttemptsAfterCommit(Long userId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    attemptLimitRepository.reset(AttemptLimitRepository.passwordChangeKey(userId));
                } catch (DataAccessException e) {
                    log.warn("비밀번호 변경 시도 기록 초기화 실패: userId={}, 원인={}", userId, e.getClass().getSimpleName());
                }
            }
        });
    }
}
