package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.common.mail.TextMailer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AuthMailerTest {

    static final String FROM = "no-reply@example.com";

    PasswordResetProperties resetProps = new PasswordResetProperties("https://blog.example.com/password-reset",
            Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
    EmailVerificationProperties verifyProps = new EmailVerificationProperties(true, "https://blog.example.com/verify-email",
            Duration.ofHours(24), 3, 10, Duration.ofHours(1));
    JavaMailSender sender = mock(JavaMailSender.class);

    private AuthMailer mailer(JavaMailSender available, PasswordResetProperties reset, EmailVerificationProperties verify) {
        return mailer(available, reset, verify, FROM);
    }

    @SuppressWarnings("unchecked")
    private AuthMailer mailer(JavaMailSender available, PasswordResetProperties reset, EmailVerificationProperties verify, String from) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        given(provider.getIfAvailable()).willReturn(available);
        return new AuthMailer(new TextMailer(provider, from), reset, verify);
    }

    private SimpleMailMessage sent() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("재설정 메일: 보내는 사람·받는 사람·제목과, 토큰을 붙인 링크·유효 시간을 담아 보낸다")
    void sendPasswordReset() {
        mailer(sender, resetProps, verifyProps).sendPasswordReset(1L, "user@example.com", "TOKEN123");

        SimpleMailMessage message = sent();
        assertThat(message.getFrom()).isEqualTo(FROM);
        assertThat(message.getTo()).containsExactly("user@example.com");
        assertThat(message.getSubject()).isEqualTo(AuthMailer.PASSWORD_RESET_SUBJECT);
        assertThat(message.getText()).contains("https://blog.example.com/password-reset?token=TOKEN123").contains("30분");
    }

    @Test
    @DisplayName("이메일 인증 메일: 보내는 사람·제목·링크·유효 시간(시간 단위)을 담아 보낸다")
    void sendEmailVerification() {
        mailer(sender, resetProps, verifyProps).sendEmailVerification(2L, "user@example.com", "TOKEN456");

        SimpleMailMessage message = sent();
        assertThat(message.getFrom()).isEqualTo(FROM);
        assertThat(message.getTo()).containsExactly("user@example.com");
        assertThat(message.getSubject()).isEqualTo(AuthMailer.EMAIL_VERIFICATION_SUBJECT);
        assertThat(message.getText()).contains("https://blog.example.com/verify-email?token=TOKEN456").contains("24시간");
    }

    @Test
    @DisplayName("발송 실패는 예외로 던지지 않는다(비동기 실행기로 전파하지 않고 로그만 남긴다)")
    void send_failure_swallowed() {
        doThrow(new MailSendException("down")).when(sender).send(any(SimpleMailMessage.class));
        AuthMailer mailer = mailer(sender, resetProps, verifyProps);

        assertThatCode(() -> mailer.sendPasswordReset(1L, "user@example.com", "T")).doesNotThrowAnyException();
        assertThatCode(() -> mailer.sendEmailVerification(1L, "user@example.com", "T")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SMTP가 없으면 보내지 않는다")
    void send_noSmtp() {
        AuthMailer mailer = mailer(null, resetProps, verifyProps);

        assertThatCode(() -> mailer.sendPasswordReset(1L, "a@a.com", "T")).doesNotThrowAnyException();
        assertThatCode(() -> mailer.sendEmailVerification(1L, "a@a.com", "T")).doesNotThrowAnyException();
        verifyNoInteractions(sender);
    }

    @Test
    @DisplayName("용도별 사용 가능 여부: SMTP가 없거나 해당 용도의 설정이 없으면 그 용도만 사용할 수 없다")
    void isAvailable() {
        assertThat(mailer(sender, resetProps, verifyProps).isPasswordResetAvailable()).isTrue();
        assertThat(mailer(sender, resetProps, verifyProps).isEmailVerificationAvailable()).isTrue();
        assertThat(mailer(null, resetProps, verifyProps).isPasswordResetAvailable()).isFalse();
        assertThat(mailer(null, resetProps, verifyProps).isEmailVerificationAvailable()).isFalse();

        PasswordResetProperties noResetLink = new PasswordResetProperties("", Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
        AuthMailer onlyVerify = mailer(sender, noResetLink, verifyProps);
        assertThat(onlyVerify.isPasswordResetAvailable()).isFalse();
        assertThat(onlyVerify.isEmailVerificationAvailable()).isTrue();

        EmailVerificationProperties noVerifyLink = new EmailVerificationProperties(true, "", Duration.ofHours(24), 3, 10, Duration.ofHours(1));
        AuthMailer onlyReset = mailer(sender, resetProps, noVerifyLink);
        assertThat(onlyReset.isPasswordResetAvailable()).isTrue();
        assertThat(onlyReset.isEmailVerificationAvailable()).isFalse();

        AuthMailer noFrom = mailer(sender, resetProps, verifyProps, " ");
        assertThat(noFrom.isPasswordResetAvailable()).as("보내는 사람은 두 용도가 함께 쓴다").isFalse();
        assertThat(noFrom.isEmailVerificationAvailable()).isFalse();
    }
}
