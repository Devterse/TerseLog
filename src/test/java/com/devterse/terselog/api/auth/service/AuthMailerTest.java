package com.devterse.terselog.api.auth.service;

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

class PasswordResetMailerTest {

    PasswordResetProperties properties = new PasswordResetProperties("https://blog.example.com/password-reset", "no-reply@example.com",
            Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
    JavaMailSender sender = mock(JavaMailSender.class);

    @SuppressWarnings("unchecked")
    private PasswordResetMailer mailer(JavaMailSender available, PasswordResetProperties props) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        given(provider.getIfAvailable()).willReturn(available);
        return new PasswordResetMailer(provider, props);
    }

    @Test
    @DisplayName("보내는 사람·받는 사람·제목과, 토큰을 붙인 링크·유효 시간을 담아 보낸다")
    void send() {
        mailer(sender, properties).send(1L, "user@example.com", "TOKEN123");

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(captor.capture());
        SimpleMailMessage message = captor.getValue();
        assertThat(message.getFrom()).isEqualTo("no-reply@example.com");
        assertThat(message.getTo()).containsExactly("user@example.com");
        assertThat(message.getSubject()).isEqualTo(PasswordResetMailer.SUBJECT);
        assertThat(message.getText()).contains("https://blog.example.com/password-reset?token=TOKEN123").contains("30분");
    }

    @Test
    @DisplayName("발송 실패는 예외로 던지지 않는다(비동기 실행기로 전파하지 않고 로그만 남긴다)")
    void send_failure_swallowed() {
        doThrow(new MailSendException("down")).when(sender).send(any(SimpleMailMessage.class));

        assertThatCode(() -> mailer(sender, properties).send(1L, "user@example.com", "T")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SMTP가 없거나 링크 설정이 없으면 사용할 수 없다")
    void isAvailable() {
        assertThat(mailer(sender, properties).isAvailable()).isTrue();
        assertThat(mailer(null, properties).isAvailable()).isFalse();
        PasswordResetProperties noLink = new PasswordResetProperties("", "no-reply@example.com", Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
        assertThat(mailer(sender, noLink).isAvailable()).isFalse();
    }
}
