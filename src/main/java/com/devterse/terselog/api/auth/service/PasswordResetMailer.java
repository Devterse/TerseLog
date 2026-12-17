package com.devterse.terselog.api.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 비밀번호 재설정 메일 발송. SMTP(spring.mail.host)와 링크 설정이 모두 있어야 보낼 수 있다.
 * 발송은 비동기다: 가입된 이메일만 메일을 보내므로, 요청 스레드에서 보내면 응답 시간 차이로 가입 여부가 드러난다.
 * 메일 주소·토큰은 로그에 남기지 않는다(회원 id만).
 */
@Slf4j
@Component
public class PasswordResetMailer {

    static final String SUBJECT = "[TerseLog] 비밀번호 재설정 안내";
    private static final String TOKEN_PARAM = "?token=";

    private final ObjectProvider<JavaMailSender> mailSender;
    private final PasswordResetProperties properties;

    public PasswordResetMailer(ObjectProvider<JavaMailSender> mailSender, PasswordResetProperties properties) {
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
            log.warn("SMTP 설정이 없어 비밀번호 재설정 메일을 보내지 않음: userId={}", userId);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(to);
        message.setSubject(SUBJECT);
        message.setText(body(token));
        try {
            sender.send(message);
            log.info("비밀번호 재설정 메일 발송: userId={}", userId);
        } catch (MailException e) {
            log.error("비밀번호 재설정 메일 발송 실패: userId={}, 원인={}", userId, e.getClass().getSimpleName());
        }
    }

    String body(String token) {
        return """
                비밀번호 재설정을 요청하셨습니다.
                아래 링크에서 %d분 안에 새 비밀번호를 설정하세요. 링크는 한 번만 쓸 수 있습니다.

                %s

                요청하지 않았다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.
                """.formatted(properties.tokenTtl().toMinutes(), properties.linkBase() + TOKEN_PARAM + token);
    }
}
