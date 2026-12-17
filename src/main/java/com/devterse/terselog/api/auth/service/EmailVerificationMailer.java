package com.devterse.terselog.api.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 이메일 인증 메일 발송. SMTP(spring.mail.host)와 링크 설정이 모두 있어야 보낼 수 있다.
 * 발송은 비동기다: 재발송 요청은 인증이 필요한 계정에만 메일을 보내므로, 동기로 보내면 응답 시간으로 가입 여부가 드러난다.
 * 메일 주소·토큰은 로그에 남기지 않는다(회원 id만).
 */
@Slf4j
@Component
public class EmailVerificationMailer {

    static final String SUBJECT = "[TerseLog] 이메일 인증 안내";
    private static final String TOKEN_PARAM = "?token=";

    private final ObjectProvider<JavaMailSender> mailSender;
    private final EmailVerificationProperties properties;

    public EmailVerificationMailer(ObjectProvider<JavaMailSender> mailSender, EmailVerificationProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    public boolean isAvailable() {
        return properties.isConfigured() && mailSender.getIfAvailable() != null;
    }

    @Async
    public void send(Long userId, String to, String token) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("SMTP 설정이 없어 이메일 인증 메일을 보내지 않음: userId={}", userId);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(to);
        message.setSubject(SUBJECT);
        message.setText(body(token));
        try {
            sender.send(message);
            log.info("이메일 인증 메일 발송: userId={}", userId);
        } catch (MailException e) {
            log.error("이메일 인증 메일 발송 실패: userId={}, 원인={}", userId, e.getClass().getSimpleName());
        }
    }

    String body(String token) {
        return """
                TerseLog 이메일 인증 안내입니다.
                아래 링크를 %d시간 안에 열어 이메일을 인증하세요. 인증해야 로그인할 수 있습니다. 링크는 한 번만 쓸 수 있습니다.

                %s

                가입하거나 이메일을 바꾼 적이 없다면 이 메일을 무시하세요.
                """.formatted(properties.tokenTtl().toHours(), properties.linkBase() + TOKEN_PARAM + token);
    }
}
