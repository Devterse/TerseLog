package com.devterse.terselog.api.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/**
 * 비밀번호 재설정 설정({@code app.password-reset.*}).
 *
 * @param linkBase           메일 링크의 프론트 페이지 주소(예: {@code https://blog.example.com/password-reset}). 링크는 {@code {linkBase}?token=...}.
 *                           비우면 재설정 메일을 보내지 않는다(요청은 503)
 * @param tokenTtl           재설정 토큰 유효 시간
 * @param emailRequestLimit  같은 이메일로 창 안에 보낼 수 있는 요청 수(가입 여부와 관계없이 센다)
 * @param ipRequestLimit     같은 IP에서 창 안에 보낼 수 있는 요청 수
 * @param requestWindow      요청 수를 세는 고정 창
 */
@ConfigurationProperties(prefix = "app.password-reset")
public record PasswordResetProperties(String linkBase, Duration tokenTtl,
                                      int emailRequestLimit, int ipRequestLimit, Duration requestWindow) {

    public PasswordResetProperties {
        linkBase = MailLinkBase.normalize(linkBase, "app.password-reset.link-base");
        Objects.requireNonNull(tokenTtl, "app.password-reset.token-ttl");
        Objects.requireNonNull(requestWindow, "app.password-reset.request-window");
    }

    /** 메일 링크를 만들 수 있는지(링크 주소가 있는지) */
    public boolean hasLink() {
        return !linkBase.isEmpty();
    }
}
