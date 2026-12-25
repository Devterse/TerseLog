package com.devterse.terselog.api.auth.jwt;

import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.util.Objects;

/**
 * JWT·Refresh Token 설정({@code app.jwt.*}). secret은 환경변수 {@code JWT_SECRET}으로 주입한다(application.properties).
 * 값이 빠지면 기동 시 바로 실패한다.
 */
@Getter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {
    private final SecretKey secretKey;
    private final Duration accessTtl;
    private final Duration refreshTtl;
    // 최초 로그인부터 로테이션을 이어 가도 세션을 유지할 수 있는 최대 기간
    private final Duration refreshAbsoluteMax;
    // 로테이션 직후 이 시간 안의 재사용은 탈취가 아니라 응답 유실·동시 갱신(빠른 새로고침, 여러 탭)으로 보고 새 토큰을 다시 발급한다
    private final Duration refreshReuseGrace;

    public JwtProperties(String secret, Duration accessTtl, Duration refreshTtl,
                     Duration refreshAbsoluteMax, Duration refreshReuseGrace) {
        this.secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(Objects.requireNonNull(secret, "app.jwt.secret")));
        this.accessTtl = Objects.requireNonNull(accessTtl, "app.jwt.access-ttl");
        this.refreshTtl = Objects.requireNonNull(refreshTtl, "app.jwt.refresh-ttl");
        this.refreshAbsoluteMax = Objects.requireNonNull(refreshAbsoluteMax, "app.jwt.refresh-absolute-max");
        this.refreshReuseGrace = Objects.requireNonNull(refreshReuseGrace, "app.jwt.refresh-reuse-grace");
    }
}
