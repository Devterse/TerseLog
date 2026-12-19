package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Objects;

/**
 * 가입 이메일 인증 설정({@code app.email-verification.*}).
 *
 * @param required           인증을 요구할지. false면 가입 즉시 인증된 것으로 보고 메일을 보내지 않는다(SMTP가 없는 환경용)
 * @param linkBase           메일 링크의 프론트 페이지 주소(예: {@code https://blog.example.com/verify-email}). 링크는 {@code {linkBase}?token=...}
 * @param mailFrom           보내는 사람 주소
 * @param tokenTtl           인증 토큰 유효 시간
 * @param emailRequestLimit  재발송: 같은 이메일로 창 안에 보낼 수 있는 요청 수
 * @param ipRequestLimit     재발송: 같은 IP에서 창 안에 보낼 수 있는 요청 수
 * @param requestWindow      재발송 요청 수를 세는 고정 창
 */
@ConfigurationProperties(prefix = "app.email-verification")
public record EmailVerificationProperties(boolean required, String linkBase, String mailFrom, Duration tokenTtl,
                                          int emailRequestLimit, int ipRequestLimit, Duration requestWindow) {

    public EmailVerificationProperties {
        linkBase = StringUtils.hasText(linkBase) ? linkBase.strip() : "";
        if (!linkBase.isEmpty() && !AuthConstants.MAIL_LINK_BASE_PATTERN.matcher(linkBase).matches()) {
            throw new IllegalStateException("app.email-verification.link-base는 http(s)://호스트[:포트]/경로 형식이어야 합니다(쿼리 없이).");
        }
        mailFrom = StringUtils.hasText(mailFrom) ? mailFrom.strip() : "";
        Objects.requireNonNull(tokenTtl, "app.email-verification.token-ttl");
        Objects.requireNonNull(requestWindow, "app.email-verification.request-window");
    }

    /** 메일 링크를 만들 수 있는지(링크 주소·보내는 사람이 모두 있는지) */
    public boolean isConfigured() {
        return !linkBase.isEmpty() && !mailFrom.isEmpty();
    }
}
