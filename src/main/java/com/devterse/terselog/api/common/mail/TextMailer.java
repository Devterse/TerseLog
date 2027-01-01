package com.devterse.terselog.api.common.mail;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * 글자로만 된 메일 한 통을 보낸다. SMTP(spring.mail.host)와 보내는 사람(app.mail.from)이 모두 있어야 보낼 수 있다.
 * 부르는 쪽이 비동기({@code @Async})로 감싼다. 메일 주소·내용은 로그에 남기지 않는다(회원 id만).
 */
@Slf4j
@Component
public class TextMailer {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String mailFrom;

    public TextMailer(ObjectProvider<JavaMailSender> mailSender, @Value("${app.mail.from}") String mailFrom) {
        this.mailSender = mailSender;
        this.mailFrom = mailFrom.strip();
    }

    public boolean isAvailable() {
        return !mailFrom.isEmpty() && mailSender.getIfAvailable() != null;
    }

    /** 메일 서버가 받았으면 true. 실패해도 예외를 던지지 않고 로그만 남긴다. purpose는 로그에 적을 메일 종류다 */
    public boolean send(String purpose, String to, String subject, String text, Long userId) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("SMTP 설정이 없어 {} 메일을 보내지 않음: userId={}", purpose, userId);
            return false;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            sender.send(message);
            log.info("{} 메일 발송: userId={}", purpose, userId);
            return true;
        } catch (MailException e) {
            log.error("{} 메일 발송 실패: userId={}, 원인={}", purpose, userId, e.getClass().getSimpleName());
            return false;
        }
    }
}
