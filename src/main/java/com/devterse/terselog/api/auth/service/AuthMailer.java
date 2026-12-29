package com.devterse.terselog.api.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 인증 메일(비밀번호 재설정, 이메일 인증) 발송. SMTP(spring.mail.host)·보내는 사람(app.mail.from)·용도별 링크 설정이 모두 있어야 보낼 수 있다.
 * 발송은 비동기다: 가입된(또는 인증이 필요한) 계정에만 메일을 보내므로, 요청 스레드에서 보내면 응답 시간 차이로 가입 여부가 드러난다.
 * {@code @Async} 메서드는 다른 빈(PasswordResetService, EmailVerificationService)에서만 부른다(자기 호출은 비동기가 적용되지 않는다).
 * 메일 주소·토큰은 로그에 남기지 않는다(회원 id만).
 */
@Slf4j
@Component
public class AuthMailer {

    static final String PASSWORD_RESET_SUBJECT = "[TerseLog] 비밀번호 재설정 안내";
    static final String EMAIL_VERIFICATION_SUBJECT = "[TerseLog] 이메일 인증 안내";
    private static final String PASSWORD_RESET_PURPOSE = "비밀번호 재설정";
    private static final String EMAIL_VERIFICATION_PURPOSE = "이메일 인증";
    private static final String TOKEN_PARAM = "?token=";

    private final ObjectProvider<JavaMailSender> mailSender;
    private final PasswordResetProperties passwordResetProperties;
    private final EmailVerificationProperties emailVerificationProperties;
    private final String mailFrom;

    public AuthMailer(ObjectProvider<JavaMailSender> mailSender, PasswordResetProperties passwordResetProperties,
                      EmailVerificationProperties emailVerificationProperties,
                      @Value("${app.mail.from}") String mailFrom) {
        this.mailSender = mailSender;
        this.passwordResetProperties = passwordResetProperties;
        this.emailVerificationProperties = emailVerificationProperties;
        this.mailFrom = mailFrom.strip();
    }

    public boolean isPasswordResetAvailable() {
        return passwordResetProperties.hasLink() && canSend();
    }

    public boolean isEmailVerificationAvailable() {
        return emailVerificationProperties.hasLink() && canSend();
    }

    private boolean canSend() {
        return !mailFrom.isEmpty() && mailSender.getIfAvailable() != null;
    }

    @Async
    public void sendPasswordReset(Long userId, String to, String token) {
        send(PASSWORD_RESET_PURPOSE, to, PASSWORD_RESET_SUBJECT,
                passwordResetBody(token), userId);
    }

    @Async
    public void sendEmailVerification(Long userId, String to, String token) {
        send(EMAIL_VERIFICATION_PURPOSE, to, EMAIL_VERIFICATION_SUBJECT,
                emailVerificationBody(token), userId);
    }

    private void send(String purpose, String to, String subject, String text, Long userId) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("SMTP 설정이 없어 {} 메일을 보내지 않음: userId={}", purpose, userId);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            sender.send(message);
            log.info("{} 메일 발송: userId={}", purpose, userId);
        } catch (MailException e) {
            log.error("{} 메일 발송 실패: userId={}, 원인={}", purpose, userId, e.getClass().getSimpleName());
        }
    }

    String passwordResetBody(String token) {
        return """
                비밀번호 재설정을 요청하셨습니다.
                아래 링크에서 %d분 안에 새 비밀번호를 설정하세요. 링크는 한 번만 쓸 수 있습니다.

                %s

                요청하지 않았다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.
                """.formatted(passwordResetProperties.tokenTtl().toMinutes(),
                passwordResetProperties.linkBase() + TOKEN_PARAM + token);
    }

    String emailVerificationBody(String token) {
        return """
                TerseLog 이메일 인증 안내입니다.
                아래 링크를 %d시간 안에 열어 이메일을 인증하세요. 인증해야 로그인할 수 있습니다. 링크는 한 번만 쓸 수 있습니다.

                %s

                가입하거나 이메일을 바꾼 적이 없다면 이 메일을 무시하세요.
                """.formatted(emailVerificationProperties.tokenTtl().toHours(),
                emailVerificationProperties.linkBase() + TOKEN_PARAM + token);
    }
}
