package com.devterse.terselog.api.user.bootstrap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class AdminAccountPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(AdminAccountProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    @DisplayName("app.admin.* 값이 모두 있으면 바인딩되고 hasAllValues가 true다")
    void bind_all() {
        runner.withPropertyValues("app.admin.username=boss", "app.admin.email=boss@example.com", "app.admin.nickname=Boss",
                        "app.admin.password=pw-12345678", "app.admin.fail-on-invalid=true")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    AdminAccountProperties p = ctx.getBean(AdminAccountProperties.class);
                    assertThat(p.getUsername()).isEqualTo("boss");
                    assertThat(p.getEmail()).isEqualTo("boss@example.com");
                    assertThat(p.getNickname()).isEqualTo("Boss");
                    assertThat(p.getPassword()).isEqualTo("pw-12345678");
                    assertThat(p.isFailOnInvalid()).isTrue();
                    assertThat(p.hasAnyValue()).isTrue();
                    assertThat(p.hasAllValues()).isTrue();
                    assertThat(p.missingEnvNames()).isEmpty();
                });
    }

    @Test
    @DisplayName("빈 문자열(${ADMIN_*:} 기본값)은 null로 보고 값 없음이며 failOnInvalid 기본은 false다")
    void bind_emptyStringsAreNull() {
        runner.withPropertyValues("app.admin.username=", "app.admin.email=", "app.admin.nickname=", "app.admin.password=")
                .run(ctx -> {
                    AdminAccountProperties p = ctx.getBean(AdminAccountProperties.class);
                    assertThat(p.getUsername()).isNull();
                    assertThat(p.getEmail()).isNull();
                    assertThat(p.getNickname()).isNull();
                    assertThat(p.getPassword()).isNull();
                    assertThat(p.hasAnyValue()).isFalse();
                    assertThat(p.hasAllValues()).isFalse();
                    assertThat(p.isFailOnInvalid()).isFalse();
                    assertThat(p.missingEnvNames()).containsExactly("ADMIN_USERNAME", "ADMIN_EMAIL", "ADMIN_NICKNAME", "ADMIN_PASSWORD");
                });
    }

    @Test
    @DisplayName("공백뿐인 값도 값 없음으로 본다")
    void bind_blankIsNull() {
        runner.withPropertyValues("app.admin.username=   ", "app.admin.password=pw-12345678")
                .run(ctx -> {
                    AdminAccountProperties p = ctx.getBean(AdminAccountProperties.class);
                    assertThat(p.getUsername()).isNull();
                    assertThat(p.hasAnyValue()).isTrue();
                    assertThat(p.hasAllValues()).isFalse();
                    assertThat(p.missingEnvNames()).containsExactly("ADMIN_USERNAME", "ADMIN_EMAIL", "ADMIN_NICKNAME");
                });
    }

    @Test
    @DisplayName("설정이 전혀 없어도 컨텍스트가 뜨고 값은 모두 없다")
    void bind_nothing() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(AdminAccountProperties.class).hasAnyValue()).isFalse();
        });
    }

    @Test
    @DisplayName("toString은 비밀번호·이메일 값을 노출하지 않는다")
    void toString_noSecrets() {
        AdminAccountProperties p = new AdminAccountProperties("boss", "boss@example.com", "Boss", "pw-12345678", false);

        assertThat(p.toString()).doesNotContain("pw-12345678").doesNotContain("boss@example.com");
    }
}
