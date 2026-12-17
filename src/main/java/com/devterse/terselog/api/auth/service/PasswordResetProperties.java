package com.devterse.terselog.api.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 비밀번호 재설정 설정({@code app.password-reset.*}).
 *
 * @param linkBase           메일 링크의 프론트 페이지 주소(예: {@code https://blog.example.com/password-reset}). 링크는 {@code {linkBase}?token=...}.
 *                           비우면 재설정 메일을 보내지 않는다(요청은 503)
 * @param mailFrom           보내는 사람 주소
 * @param tokenTtl           재설정 토큰 유효 시간
 * @param emailRequestLimit  같은 이메일로 창 안에 보낼 수 있는 요청 수(가입 여부와 관계없이 센다)
 * @param ipRequestLimit     같은 IP에서 창 안에 보낼 수 있는 요청 수
 * @param requestWindow      요청 수를 세는 고정 창
 */
@ConfigurationProperties(prefix = "app.password-reset")
public record PasswordResetProperties(String linkBase, String mailFrom, Duration tokenTtl,
                                      int emailRequestLimit, int ipRequestLimit, Duration requestWindow) {

    // scheme://host[:port]/경로. 쿼리·조각이 있으면 ?token= 을 붙일 수 없으므로 거부한다
    private static final Pattern LINK_BASE_PATTERN = Pattern.compile("^https?://[A-Za-z0-9.-]+(:\\d{1,5})?(/[^?#\\s]*)?$");

    public PasswordResetProperties {
        linkBase = StringUtils.hasText(linkBase) ? linkBase.strip() : "";
        if (!linkBase.isEmpty() && !LINK_BASE_PATTERN.matcher(linkBase).matches()) {
            throw new IllegalStateException("app.password-reset.link-base는 http(s)://호스트[:포트]/경로 형식이어야 합니다(쿼리 없이).");
        }
        mailFrom = StringUtils.hasText(mailFrom) ? mailFrom.strip() : "";
        Objects.requireNonNull(tokenTtl, "app.password-reset.token-ttl");
        Objects.requireNonNull(requestWindow, "app.password-reset.request-window");
    }

    /** 메일 링크를 만들 수 있는지(링크 주소·보내는 사람이 모두 있는지) */
    public boolean isConfigured() {
        return !linkBase.isEmpty() && !mailFrom.isEmpty();
    }
}
