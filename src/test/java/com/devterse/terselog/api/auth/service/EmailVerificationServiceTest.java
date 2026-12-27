package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository.VerificationTokenOwner;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserJoinedEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    static final String IP = "203.0.113.7";

    @Mock UserRepository userRepository;
    @Mock EmailVerificationTokenRepository tokenRepository;
    @Mock AuthMailer mailer;
    @Mock RateLimiter rateLimiter;

    private EmailVerificationService service(boolean required) {
        EmailVerificationProperties properties = new EmailVerificationProperties(required, "https://blog.example.com/verify-email",
                "no-reply@example.com", Duration.ofHours(24), 3, 10, Duration.ofHours(1));
        return new EmailVerificationService(userRepository, tokenRepository, mailer, properties, rateLimiter,
                new MailRequestRateLimiter(rateLimiter, 20), TransactionOperations.withoutTransaction(), Runnable::run);
    }

    private static User user(Long id, String email, boolean verified) {
        User user = User.builder().email(email).nickname("n" + id).password("pw").emailVerified(verified).build();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static void runAfterCommit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    @Test
    @DisplayName("인증을 요구하면 가입 이벤트에서 바로 보내지 않고, 커밋 후에 토큰을 만들어 메일을 보낸다")
    void onUserJoined_sendsAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(tokenRepository.issue(1L, "a@a.com", Duration.ofHours(24))).willReturn("tok");

        service(true).onUserJoined(new UserJoinedEvent(1L, "a@a.com"));
        verifyNoInteractions(tokenRepository);

        runAfterCommit();
        verify(mailer).sendEmailVerification(1L, "a@a.com", "tok");
    }

    @Test
    @DisplayName("커밋 후 토큰 발급은 실행기로 넘기고 바로 돌아온다(afterCommit은 DB 연결을 놓기 전이라 Redis를 직접 부르지 않는다)")
    void onUserJoined_afterCommit_handsOffToExecutor() {
        TransactionSynchronizationManager.initSynchronization();
        java.util.List<Runnable> queued = new java.util.ArrayList<>();
        EmailVerificationService service = new EmailVerificationService(userRepository, tokenRepository, mailer,
                new EmailVerificationProperties(true, "https://blog.example.com/verify-email", "no-reply@example.com",
                        Duration.ofHours(24), 3, 10, Duration.ofHours(1)),
                rateLimiter, new MailRequestRateLimiter(rateLimiter, 20), TransactionOperations.withoutTransaction(), queued::add);
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(tokenRepository.issue(1L, "a@a.com", Duration.ofHours(24))).willReturn("tok");

        service.onUserJoined(new UserJoinedEvent(1L, "a@a.com"));
        runAfterCommit();
        verifyNoInteractions(tokenRepository);   // afterCommit 안에서는 Redis를 부르지 않았다

        queued.forEach(Runnable::run);
        verify(mailer).sendEmailVerification(1L, "a@a.com", "tok");
    }

    @Test
    @DisplayName("실행기가 작업을 거부해도 커밋 후 처리는 예외를 던지지 않는다(가입은 이미 커밋됨)")
    void onUserJoined_executorRejects_swallowed() {
        TransactionSynchronizationManager.initSynchronization();
        EmailVerificationService service = new EmailVerificationService(userRepository, tokenRepository, mailer,
                new EmailVerificationProperties(true, "https://blog.example.com/verify-email", "no-reply@example.com",
                        Duration.ofHours(24), 3, 10, Duration.ofHours(1)),
                rateLimiter, new MailRequestRateLimiter(rateLimiter, 20), TransactionOperations.withoutTransaction(),
                task -> { throw new java.util.concurrent.RejectedExecutionException("full"); });

        service.onUserJoined(new UserJoinedEvent(1L, "a@a.com"));

        org.assertj.core.api.Assertions.assertThatCode(EmailVerificationServiceTest::runAfterCommit).doesNotThrowAnyException();
        verifyNoInteractions(tokenRepository);
    }

    @Test
    @DisplayName("인증을 요구하지 않으면 가입 즉시 인증 처리하고 메일을 보내지 않는다")
    void onUserJoined_notRequired_verifiesImmediately() {
        User user = user(1L, "a@a.com", false);
        given(userRepository.findById(1L)).willReturn(Optional.of(user));

        service(false).onUserJoined(new UserJoinedEvent(1L, "a@a.com"));

        assertThat(user.isEmailVerified()).isTrue();
        verifyNoInteractions(tokenRepository, mailer);
    }

    @Test
    @DisplayName("커밋 후 토큰 발급이 Redis 오류로 실패해도 예외를 던지지 않는다(가입은 이미 커밋됨)")
    void afterCommit_redisFailure_swallowed() {
        TransactionSynchronizationManager.initSynchronization();
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(tokenRepository.issue(any(), anyString(), any())).willThrow(new IllegalStateException("redis down"));

        service(true).onUserJoined(new UserJoinedEvent(1L, "a@a.com"));
        runAfterCommit();

        verify(mailer, never()).sendEmailVerification(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("이메일을 바꾸면 커밋 후 새 주소로 메일을 보내고, 인증을 요구하지 않으면 바로 인증 처리한다")
    void onEmailChanged() {
        TransactionSynchronizationManager.initSynchronization();
        User user = user(1L, "new@a.com", false);
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(tokenRepository.issue(1L, "new@a.com", Duration.ofHours(24))).willReturn("tok");

        service(true).onEmailChanged(user);
        runAfterCommit();
        verify(mailer).sendEmailVerification(1L, "new@a.com", "tok");

        User other = user(2L, "x@a.com", false);
        service(false).onEmailChanged(other);
        assertThat(other.isEmailVerified()).isTrue();
    }

    @Test
    @DisplayName("재발송은 인증이 필요한 회원에게만 보내고, 이미 인증했거나 없는 이메일은 조용히 끝난다")
    void resend() {
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(rateLimiter.tryAcquire(anyString(), anyInt(), any())).willReturn(true);
        given(userRepository.findByEmailAndDeletedFalse("a@a.com")).willReturn(Optional.of(user(1L, "a@a.com", false)));
        given(userRepository.findByEmailAndDeletedFalse("b@a.com")).willReturn(Optional.of(user(2L, "b@a.com", true)));
        given(userRepository.findByEmailAndDeletedFalse("c@a.com")).willReturn(Optional.empty());
        given(tokenRepository.issue(1L, "a@a.com", Duration.ofHours(24))).willReturn("tok");

        EmailVerificationService service = service(true);
        service.resend(" a@a.com ", IP);
        service.resend("b@a.com", IP);
        service.resend("c@a.com", IP);

        verify(mailer).sendEmailVerification(1L, "a@a.com", "tok");
        verify(tokenRepository, times(1)).issue(any(), anyString(), any());
    }

    @Test
    @DisplayName("재발송 요청이 IP나 이메일 해시(앞뒤 공백 제거·소문자) 한도를 넘으면 a026(429)이고(이메일을 Redis 키에 평문으로 남기지 않는다) 회원을 조회하지 않는다")
    void resend_rateLimited() {
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(rateLimiter.tryAcquire(eq("emailverify:ip:" + IP), eq(10), any())).willReturn(true);
        // SHA-256("a@a.com")
        given(rateLimiter.tryAcquire(eq("emailverify:email:7dcb0cd247aa94896e665c337696a7be18d387a78d6d55b4854b7ff7d5925042"), eq(3), any())).willReturn(false);

        assertThatThrownBy(() -> service(true).resend(" A@a.com ", IP))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.EMAIL_VERIFICATION_RATE_LIMITED));
        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("DB가 악센트를 무시하고 찾은 회원에게는 재발송하지 않는다(글자만 바꿔 이메일별 한도를 피하지 못하게)")
    void resend_accentVariant_notSent() {
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(rateLimiter.tryAcquire(anyString(), anyInt(), any())).willReturn(true);
        given(userRepository.findByEmailAndDeletedFalse("vìctim@a.com")).willReturn(Optional.of(user(1L, "victim@a.com", false)));

        service(true).resend("vìctim@a.com", IP);

        verifyNoInteractions(tokenRepository);
    }

    @Test
    @DisplayName("재발송과 이메일 변경은 같은 IP의 하루 메일 한도를 넘으면 a026(429)이다")
    void dailyLimited() {
        given(mailer.isEmailVerificationAvailable()).willReturn(true);
        given(rateLimiter.tryAcquire(anyString(), anyInt(), eq(Duration.ofHours(1)))).willReturn(true);
        given(rateLimiter.tryAcquire("mail:day:ip:" + IP, 20, Duration.ofDays(1))).willReturn(false);

        for (Runnable request : new Runnable[]{() -> service(true).resend("a@a.com", IP), () -> service(true).checkEmailChangeAllowed(IP)}) {
            assertThatThrownBy(request::run).isInstanceOfSatisfying(AuthException.class,
                    e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.EMAIL_VERIFICATION_RATE_LIMITED));
        }
        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("메일을 보낼 수 없으면 재발송은 a027(503), 인증을 요구하지 않으면 아무것도 하지 않는다")
    void resend_unavailableOrNotRequired() {
        given(mailer.isEmailVerificationAvailable()).willReturn(false);
        assertThatThrownBy(() -> service(true).resend("a@a.com", IP))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.EMAIL_VERIFICATION_UNAVAILABLE));

        service(false).resend("a@a.com", IP);
        verifyNoInteractions(rateLimiter, userRepository);
    }

    @Test
    @DisplayName("확인: 토큰이 맞으면 인증하고, 발급 뒤 이메일을 바꿨거나 탈퇴했으면 a025(400)이다")
    void confirm() {
        User user = user(1L, "a@a.com", false);
        VerificationTokenOwner owner = mock(VerificationTokenOwner.class);
        given(owner.userId()).willReturn(1L);
        given(tokenRepository.consume("ok")).willReturn(Optional.of(owner));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(owner.issuedFor("a@a.com")).willReturn(true);

        service(true).confirm("ok");
        assertThat(user.isEmailVerified()).isTrue();

        VerificationTokenOwner stale = mock(VerificationTokenOwner.class);
        given(stale.userId()).willReturn(1L);
        given(stale.issuedFor("a@a.com")).willReturn(false);
        given(tokenRepository.consume("stale")).willReturn(Optional.of(stale));
        assertThatThrownBy(() -> service(true).confirm("stale"))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.EMAIL_VERIFICATION_TOKEN_INVALID));

        given(tokenRepository.consume("gone")).willReturn(Optional.empty());
        assertThatThrownBy(() -> service(true).confirm("gone")).isInstanceOf(AuthException.class);
    }
}
