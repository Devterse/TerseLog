package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.PasswordResetConfirm;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository.ResetTokenOwner;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Locale;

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

    private static final String UNKNOWN_IP = "unknown";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordResetMailer mailer;
    private final PasswordResetProperties properties;
    private final RateLimiter rateLimiter;
    private final SessionRevocationService sessionRevocationService;
    private final AttemptLimitRepository attemptLimitRepository;

    @Transactional(readOnly = true)
    public void request(String email, String clientIp) {
        // 설정이 없으면 이메일과 관계없이 같은 503이라 가입 여부는 드러나지 않는다
        if (!mailer.isAvailable()) {
            throw AuthException.passwordResetUnavailable();
        }
        String ip = StringUtils.hasText(clientIp) ? clientIp.strip() : UNKNOWN_IP;
        String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
        if (!rateLimiter.tryAcquire(AuthConstants.RATE_PASSWORD_RESET_IP_PREFIX + ip, properties.ipRequestLimit(), properties.requestWindow())
                || !rateLimiter.tryAcquire(AuthConstants.RATE_PASSWORD_RESET_EMAIL_PREFIX + normalizedEmail,
                properties.emailRequestLimit(), properties.requestWindow())) {
            throw AuthException.passwordResetRateLimited();
        }
        userRepository.findByEmailAndDeletedFalse(email.strip()).ifPresent(this::issueAndSend);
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
        mailer.send(user.getId(), user.getEmail(), token);   // 비동기(응답 시간으로 가입 여부가 드러나지 않게)
    }

    @Transactional
    public void confirm(PasswordResetConfirm request) {
        ResetTokenOwner owner = tokenRepository.consume(request.getToken()).orElseThrow(AuthException::passwordResetTokenInvalid);
        User user = userRepository.findByIdAndDeletedFalse(owner.userId()).orElseThrow(AuthException::passwordResetTokenInvalid);
        // 발급 뒤 비밀번호 변경·재설정·모든 기기 로그아웃 등으로 버전이 바뀌었으면 쓸 수 없다
        // 발급 뒤 이메일을 바꿨으면 옛 주소로 간 링크는 쓸 수 없다(계정 변경은 tokenVersion을 올리지 않으므로 따로 확인한다).
        // 안 막으면 확인하지 않은 새 이메일이 인증되고, 이메일을 바꾼 뒤에도 옛 메일함의 링크로 계정을 가져갈 수 있다.
        // 응답은 다른 무효 토큰과 같은 a018이다(이유를 드러내지 않음)
        if (user.getTokenVersion() != owner.tokenVersion() || !owner.issuedFor(user.getEmail())) {
            throw AuthException.passwordResetTokenInvalid();
        }
        user.changePassword(passwordEncoder.encode(request.getNewPassword()));
        user.verifyEmail();   // 메일 링크를 열었으니 이메일 소유가 확인됐다(남이 내 이메일로 먼저 가입한 계정도 이렇게 되찾는다)
        // 비밀번호 변경과 같이 기존 세션을 모두 끊는다(Access는 버전 불일치, Refresh는 커밋 후 일괄 삭제)
        user.increaseTokenVersion();
        sessionRevocationService.deleteRefreshTokensAfterCommit(user.getId());
        // 현재 비밀번호를 몰라 잠겼던 비밀번호·계정 변경 시도 기록도 푼다
        attemptLimitRepository.reset(AttemptLimitRepository.passwordChangeKey(user.getId()));
        log.info("비밀번호 재설정: userId={}", user.getId());
    }
}
