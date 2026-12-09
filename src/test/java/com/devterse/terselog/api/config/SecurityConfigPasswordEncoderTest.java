package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigPasswordEncoderTest {

    // passwordEncoder()는 필드를 쓰지 않으므로 의존성 없이 생성한다
    private final PasswordEncoder encoder = new SecurityConfig(null, null, null, null).passwordEncoder();

    private static String bytes(int n) {
        return "a".repeat(n);
    }

    @Test
    @DisplayName("72바이트 비밀번호는 encode와 matches가 정상 동작한다")
    void exactly72Bytes() {
        String raw = "한글".repeat(11) + "abcd"; // 66 + 4 = 70 -> 아래에서 72로 보정
        raw = raw + "ab";
        assertThat(raw.getBytes(StandardCharsets.UTF_8)).hasSize(72);

        String hash = encoder.encode(raw);

        assertThat(encoder.matches(raw, hash)).isTrue();
        assertThat(encoder.matches(raw + "x", hash)).isFalse();
    }

    @Test
    @DisplayName("73바이트(한글 23자 + abcd)는 encode가 IllegalArgumentException, matches는 false")
    void over72Bytes() {
        String raw = "가".repeat(23) + "abcd";
        assertThat(raw.getBytes(StandardCharsets.UTF_8)).hasSize(73);
        String validHash = encoder.encode("password123");

        assertThatThrownBy(() -> encoder.encode(raw)).isInstanceOf(IllegalArgumentException.class);
        assertThat(encoder.matches(raw, validHash)).isFalse();
    }

    @Test
    @DisplayName("회귀: 앞 72바이트가 같고 뒤가 다른 비밀번호는 한쪽 해시로 다른 쪽이 매칭되지 않는다")
    void truncationRegression() {
        String base = bytes(72);
        String hash = encoder.encode(base);
        String longer = base + "tail";

        assertThat(encoder.matches(base, hash)).isTrue();
        assertThat(encoder.matches(longer, hash)).isFalse();
        assertThatThrownBy(() -> encoder.encode(longer)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("잘림 회귀: 앞 72바이트가 같은 73바이트 한글 혼합 비밀번호도 72바이트 해시와 매칭되지 않는다")
    void truncationRegression_multibyte() {
        String prefix = "가".repeat(23) + "abc"; // 69+3 = 72
        String hash = encoder.encode(prefix);

        assertThat(encoder.matches(prefix + "Z", hash)).isFalse();
    }

    @Test
    @DisplayName("upgradeEncoding은 BCrypt에 위임한다")
    void upgradeEncoding() {
        assertThat(encoder.upgradeEncoding(encoder.encode("password123"))).isFalse();
    }
}
