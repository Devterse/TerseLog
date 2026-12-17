package com.devterse.terselog.api.auth.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordResetPropertiesTest {

    private static PasswordResetProperties props(String linkBase, String mailFrom) {
        return new PasswordResetProperties(linkBase, mailFrom, Duration.ofMinutes(30), 3, 10, Duration.ofHours(1));
    }

    @Test
    @DisplayName("링크 주소와 보내는 사람이 모두 있어야 설정된 것으로 본다")
    void isConfigured() {
        assertThat(props("https://blog.example.com/password-reset", "no-reply@example.com").isConfigured()).isTrue();
        assertThat(props("", "no-reply@example.com").isConfigured()).isFalse();
        assertThat(props("https://blog.example.com/reset", null).isConfigured()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"blog.example.com/reset", "javascript:alert(1)", "https://blog.example.com/reset?x=1",
            "https://blog.example.com/reset#a", "ftp://blog.example.com"})
    @DisplayName("링크 주소가 http(s)://호스트[:포트]/경로 형식이 아니면 거부한다")
    void invalidLinkBase(String linkBase) {
        assertThatThrownBy(() -> props(linkBase, "a@b.com")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.password-reset.link-base");
    }

    @Test
    @DisplayName("포트가 있는 로컬 주소와 앞뒤 공백은 허용한다")
    void localLinkBase() {
        assertThat(props(" http://localhost:5173/password-reset ", "a@b.com").linkBase()).isEqualTo("http://localhost:5173/password-reset");
    }
}
