package com.devterse.terselog.api.auth.jwt;

import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class JwtPropertiesBindingTest {

    @Configuration
    @EnableConfigurationProperties(JwtProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    private static String secret() {
        return Base64.getEncoder().encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
    }

    @Test
    @DisplayName("app.jwt.* 값이 모두 있으면 Duration 형식으로 바인딩된다")
    void bind_allProperties() {
        runner.withPropertyValues("app.jwt.secret=" + secret(), "app.jwt.access-ttl=10m", "app.jwt.refresh-ttl=24h",
                        "app.jwt.refresh-absolute-max=30d", "app.jwt.refresh-reuse-grace=10s")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    JwtProperties config = ctx.getBean(JwtProperties.class);
                    assertThat(config.getAccessTtl()).isEqualTo(Duration.ofMinutes(10));
                    assertThat(config.getRefreshTtl()).isEqualTo(Duration.ofHours(24));
                    assertThat(config.getRefreshAbsoluteMax()).isEqualTo(Duration.ofDays(30));
                    assertThat(config.getRefreshReuseGrace()).isEqualTo(Duration.ofSeconds(10));
                    assertThat(config.getSecretKey()).isNotNull();
                });
    }

    @Test
    @DisplayName("secret이 없으면 컨텍스트 기동이 실패한다")
    void bind_missingSecret_fails() {
        runner.withPropertyValues("app.jwt.access-ttl=10m", "app.jwt.refresh-ttl=24h",
                        "app.jwt.refresh-absolute-max=30d", "app.jwt.refresh-reuse-grace=10s")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    @DisplayName("refresh-reuse-grace가 없으면 컨텍스트 기동이 실패한다")
    void bind_missingGrace_fails() {
        runner.withPropertyValues("app.jwt.secret=" + secret(), "app.jwt.access-ttl=10m", "app.jwt.refresh-ttl=24h",
                        "app.jwt.refresh-absolute-max=30d")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
