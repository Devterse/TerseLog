package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.dto.request.PasswordResetConfirm;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.MailTokenRepository;
import com.devterse.terselog.api.auth.repository.MailTokenRepository.MailTokenOwner;
import com.devterse.terselog.api.auth.repository.SocialAccountRepository;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock UserRepository userRepository;
    @Mock SocialAccountRepository socialAccountRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock MailTokenRepository tokenRepository;
    @Mock AuthMailer mailer;
    @Mock RateLimiter rateLimiter;
    @Mock SessionRevocationService sessionRevocationService;
    @Mock AttemptLimitRepository attemptLimitRepository;

    PasswordResetProperties properties = new PasswordResetProperties("https://blog.example.com/password-reset",
            Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
    PasswordResetService service;
    User user;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(userRepository, socialAccountRepository, passwordEncoder, tokenRepository, mailer, properties, new MailRequestRateLimiter(rateLimiter, 20),
                sessionRevocationService, attemptLimitRepository, TransactionOperations.withoutTransaction());
        user = User.builder().email("user@example.com").nickname("nick").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        TransactionSynchronizationManager.initSynchronization();
        lenient().when(mailer.isPasswordResetAvailable()).thenReturn(true);
        lenient().when(rateLimiter.tryAcquire(anyString(), anyInt(), any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private void rollback() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
    }

    private static void assertCode(Throwable e, AuthCode code) {
        assertThat(e).isInstanceOfSatisfying(AuthException.class, ex -> assertThat(ex.getCodeData()).isEqualTo(code));
    }

    @Test
    @DisplayName("가입된 이메일이면 현재 tokenVersion으로 토큰을 만들고 메일을 보낸다")
    void request_existing() {
        given(userRepository.findByEmailAndDeletedFalse("user@example.com")).willReturn(Optional.of(user));
        given(tokenRepository.issuePasswordReset(1L, 0, "user@example.com", Duration.ofMinutes(30))).willReturn("tok");

        service.request(" user@example.com ", "1.2.3.4");

        verify(mailer).sendPasswordReset(1L, "user@example.com", "tok");
    }

    @Test
    @DisplayName("Redis 장애(DataAccessException)로 토큰 발급이 실패해도 메일 없이 정상 반환한다(가입 여부 비노출)")
    void request_existing_redisFailure() {
        given(userRepository.findByEmailAndDeletedFalse("user@example.com")).willReturn(Optional.of(user));
        given(tokenRepository.issuePasswordReset(1L, 0, "user@example.com", Duration.ofMinutes(30))).willThrow(new RedisConnectionFailureException("down"));

        service.request("user@example.com", "1.2.3.4");

        verify(mailer, never()).sendPasswordReset(any(), any(), any());
    }

    @Test
    @DisplayName("다른 DataAccessException(타임아웃)도 같은 방식으로 삼키고 메일을 보내지 않는다")
    void request_existing_queryTimeout() {
        given(userRepository.findByEmailAndDeletedFalse("user@example.com")).willReturn(Optional.of(user));
        given(tokenRepository.issuePasswordReset(1L, 0, "user@example.com", Duration.ofMinutes(30))).willThrow(new QueryTimeoutException("timeout"));

        service.request("user@example.com", "1.2.3.4");

        verify(mailer, never()).sendPasswordReset(any(), any(), any());
    }

    @Test
    @DisplayName("DataAccessException이 아닌 예외는 삼키지 않고 전파하며 메일도 보내지 않는다")
    void request_existing_otherExceptionPropagates() {
        given(userRepository.findByEmailAndDeletedFalse("user@example.com")).willReturn(Optional.of(user));
        given(tokenRepository.issuePasswordReset(1L, 0, "user@example.com", Duration.ofMinutes(30))).willThrow(new IllegalStateException("bug"));

        assertThatThrownBy(() -> service.request("user@example.com", "1.2.3.4")).isInstanceOf(IllegalStateException.class);
        verify(mailer, never()).sendPasswordReset(any(), any(), any());
    }

    @Test
    @DisplayName("없는 이메일이면 토큰·메일 없이 같은 정상 응답(예외 없음)이다")
    void request_unknown() {
        given(userRepository.findByEmailAndDeletedFalse("nobody@example.com")).willReturn(Optional.empty());

        service.request("nobody@example.com", "1.2.3.4");

        verifyNoInteractions(tokenRepository);
        verify(mailer, never()).sendPasswordReset(any(), any(), any());
    }

    @Test
    @DisplayName("IP·이메일 해시(앞뒤 공백 제거·소문자) 기준으로 요청 수를 세고(이메일을 Redis 키에 평문으로 남기지 않는다), 넘으면 429(a020)이며 회원을 조회하지 않는다")
    void request_rateLimited() {
        // SHA-256("user@example.com")
        given(rateLimiter.tryAcquire("pwreset:email:b4c9a289323b21a01c3e940f150eb9b8c542587f1abfd8f0e1cc1ffc5e475514", 3, Duration.ofHours(1))).willReturn(false);

        assertThatThrownBy(() -> service.request(" User@Example.com ", "1.2.3.4"))
                .satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_RATE_LIMITED));
        verify(rateLimiter).tryAcquire("pwreset:ip:1.2.3.4", 10, Duration.ofHours(1));
        verifyNoInteractions(userRepository, tokenRepository);
    }

    @Test
    @DisplayName("같은 IP의 하루 메일 한도를 넘으면 429(a020)이며 회원을 조회하지 않는다")
    void request_dailyLimited() {
        given(rateLimiter.tryAcquire("mail:day:ip:1.2.3.4", 20, Duration.ofDays(1))).willReturn(false);

        assertThatThrownBy(() -> service.request("user@example.com", "1.2.3.4"))
                .satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_RATE_LIMITED));
        verifyNoInteractions(userRepository, tokenRepository);
    }

    @Test
    @DisplayName("메일 설정이 없으면 이메일과 관계없이 503(a021)이고 요청 수도 세지 않는다")
    void request_unavailable() {
        given(mailer.isPasswordResetAvailable()).willReturn(false);

        assertThatThrownBy(() -> service.request("user@example.com", "1.2.3.4"))
                .satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_UNAVAILABLE));
        verifyNoInteractions(rateLimiter, userRepository);
    }

    /** 발급 때 이메일이 {@code email}이었던 토큰의 주인(tokenVersion 0). 저장소가 쓰는 해시와 같은 SHA-256(소문자·strip) */
    private static MailTokenOwner ownerFor(String email) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(email.strip().toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new MailTokenOwner(1L, 0, java.util.HexFormat.of().formatHex(digest));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private PasswordResetConfirm confirm(String token) {
        return PasswordResetConfirm.builder().token(token).newPassword("newpassword1").build();
    }

    @Test
    @DisplayName("유효한 토큰이면 비밀번호를 바꾸고 tokenVersion을 올리며 Refresh 일괄 삭제·변경 시도 초기화를 한다")
    void confirm_success() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.encode("newpassword1")).willReturn("enc2");

        service.confirm(confirm("tok"));

        assertThat(user.getPassword()).isEqualTo("enc2");
        assertThat(user.getTokenVersion()).isEqualTo(1);
        assertThat(user.isEmailVerified()).isTrue();
        verify(sessionRevocationService).deleteRefreshTokensAfterCommit(1L);
        commit();
        verify(attemptLimitRepository).reset(AttemptLimitRepository.passwordChangeKey(1L));
    }

    @Test
    @DisplayName("없거나 이미 쓴 토큰은 400(a018)")
    void confirm_unknownToken() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(confirm("tok"))).satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_TOKEN_INVALID));
        verifyNoInteractions(userRepository, passwordEncoder, sessionRevocationService);
    }

    @Test
    @DisplayName("발급 뒤 tokenVersion이 바뀌었으면(비밀번호 변경 등) 400(a018)이고 비밀번호는 그대로다")
    void confirm_versionChanged() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        user.increaseTokenVersion();
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> service.confirm(confirm("tok"))).satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_TOKEN_INVALID));
        assertThat(user.getPassword()).isEqualTo("enc");
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("탈퇴했거나 없는 회원의 토큰은 400(a018)")
    void confirm_withdrawn() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(confirm("tok"))).satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_TOKEN_INVALID));
        verifyNoInteractions(sessionRevocationService, attemptLimitRepository, socialAccountRepository);
    }

    @Test
    @DisplayName("발급 뒤 이메일이 바뀌었으면(tokenVersion은 그대로) 400(a018)이고 비밀번호·인증 상태·세션·시도 기록을 건드리지 않는다")
    void confirm_emailChanged() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        user.changeAccount("new@example.com");   // 계정 변경은 tokenVersion을 올리지 않는다
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> service.confirm(confirm("tok"))).satisfies(e -> assertCode(e, AuthCode.PASSWORD_RESET_TOKEN_INVALID));

        assertThat(user.getTokenVersion()).isZero();
        assertThat(user.getPassword()).isEqualTo("enc");
        assertThat(user.isEmailVerified()).isFalse();
        verifyNoInteractions(sessionRevocationService, attemptLimitRepository, socialAccountRepository);
    }

    @Test
    @DisplayName("이메일이 대소문자만 바뀌었으면 같은 이메일로 보고 성공하며 부수 효과가 모두 일어난다")
    void confirm_emailCaseOnlyChanged() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        user.changeAccount("USER@Example.com");
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.encode("newpassword1")).willReturn("enc2");

        service.confirm(confirm("tok"));

        assertThat(user.getPassword()).isEqualTo("enc2");
        assertThat(user.getTokenVersion()).isEqualTo(1);
        assertThat(user.isEmailVerified()).isTrue();
        verify(sessionRevocationService).deleteRefreshTokensAfterCommit(1L);
        commit();
        verify(attemptLimitRepository).reset(AttemptLimitRepository.passwordChangeKey(1L));
    }

    @Test
    @DisplayName("변경 시도 기록 초기화는 커밋 전에는 실행되지 않고, 롤백이면 실행되지 않는다")
    void confirm_resetAttempts_notBeforeCommit_notOnRollback() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.encode("newpassword1")).willReturn("enc2");

        service.confirm(confirm("tok"));
        verify(attemptLimitRepository, never()).reset(anyString());
        rollback();

        verify(attemptLimitRepository, never()).reset(anyString());
    }

    @Test
    @DisplayName("변경 시도 기록 초기화가 DataAccessException을 던져도 재설정 요청은 성공한다(커밋 후 예외 비전파)")
    void confirm_resetAttemptsFails_notPropagated() {
        given(tokenRepository.consumePasswordReset("tok")).willReturn(Optional.of(ownerFor("user@example.com")));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.encode("newpassword1")).willReturn("enc2");
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("down"))
                .when(attemptLimitRepository).reset(AttemptLimitRepository.passwordChangeKey(1L));

        assertThatCode(() -> service.confirm(confirm("tok"))).doesNotThrowAnyException();
        assertThatCode(this::commit).doesNotThrowAnyException();

        assertThat(user.getPassword()).isEqualTo("enc2");
    }
}
