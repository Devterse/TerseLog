package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.common.mail.TextMailer;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 인증 메일(비밀번호 재설정, 이메일 인증) 발송. 메일을 보낼 수 있고({@link TextMailer}) 용도별 링크 설정이 있어야 한다.
 * 발송은 비동기다: 가입된(또는 인증이 필요한) 계정에만 메일을 보내므로, 요청 스레드에서 보내면 응답 시간 차이로 가입 여부가 드러난다.
 * {@code @Async} 메서드는 다른 빈(PasswordResetService, EmailVerificationService)에서만 부른다(자기 호출은 비동기가 적용되지 않는다).
 */
@Component
@RequiredArgsConstructor
public class AuthMailer {

    static final String PASSWORD_RESET_SUBJECT = "[TerseLog] 비밀번호 재설정 안내";
    static final String EMAIL_VERIFICATION_SUBJECT = "[TerseLog] 이메일 인증 안내";
    private static final String PASSWORD_RESET_PURPOSE = "비밀번호 재설정";
    private static final String EMAIL_VERIFICATION_PURPOSE = "이메일 인증";
    private static final String TOKEN_PARAM = "?token=";

    private final TextMailer mailer;
    private final PasswordResetProperties passwordResetProperties;
    private final EmailVerificationProperties emailVerificationProperties;

    public boolean isPasswordResetAvailable() {
        return passwordResetProperties.hasLink() && mailer.isAvailable();
    }

    public boolean isEmailVerificationAvailable() {
        return emailVerificationProperties.hasLink() && mailer.isAvailable();
    }

    @Async
    public void sendPasswordReset(Long userId, String to, String token) {
        mailer.send(PASSWORD_RESET_PURPOSE, to, PASSWORD_RESET_SUBJECT,
                passwordResetBody(token), userId);
    }

    @Async
    public void sendEmailVerification(Long userId, String to, String token) {
        mailer.send(EMAIL_VERIFICATION_PURPOSE, to, EMAIL_VERIFICATION_SUBJECT,
                emailVerificationBody(token), userId);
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
