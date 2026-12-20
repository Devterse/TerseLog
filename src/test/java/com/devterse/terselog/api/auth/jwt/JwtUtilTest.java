package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.support.JwtTestSupport;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTest {

    private final JwtUtil jwtUtil = JwtTestSupport.jwtUtil();

    @Test
    @DisplayName("발급한 토큰에서 userId와 tokenVersion을 꺼낼 수 있다")
    void parseAccessToken() {
        String token = jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 3);

        JwtUtil.AccessTokenClaims claims = jwtUtil.parseAccessToken(token);

        assertThat(claims.userId()).isEqualTo(7L);
        assertThat(claims.tokenVersion()).isEqualTo(3);
    }

    @Test
    @DisplayName("tokenVersion 0도 클레임으로 생성되고 파싱된다")
    void parseAccessToken_versionZero() {
        String token = jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 0);

        assertThat(jwtUtil.parseAccessToken(token).tokenVersion()).isZero();
    }

    @Test
    @DisplayName("tokenVersion 클레임이 없으면 MalformedJwtException")
    void parseAccessToken_missingVersion() {
        assertThatThrownBy(() -> jwtUtil.parseAccessToken(JwtTestSupport.tokenWithoutVersion(7L, "alice")))
                .isInstanceOf(MalformedJwtException.class);
    }

    @Test
    @DisplayName("userId 클레임이 없으면 MalformedJwtException")
    void parseAccessToken_missingClaim() {
        assertThatThrownBy(() -> jwtUtil.parseAccessToken(JwtTestSupport.tokenWithoutUserId("alice")))
                .isInstanceOf(MalformedJwtException.class);
    }

    @Test
    @DisplayName("exp 클레임이 없는 토큰은 userId·tokenVersion이 있어도 MalformedJwtException")
    void parseAccessToken_missingExp() {
        String token = JwtTestSupport.tokenWithoutExp(7L, "alice", 0, JwtTestSupport.KEY);

        assertThatThrownBy(() -> jwtUtil.parseAccessToken(token)).isInstanceOf(MalformedJwtException.class);
    }

    @Test
    @DisplayName("만료된 토큰은 ExpiredJwtException")
    void parseAccessToken_expired() {
        assertThatThrownBy(() -> jwtUtil.parseAccessToken(JwtTestSupport.expiredToken(1L, "a")))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("위조되거나 형식이 틀린 토큰은 JwtException")
    void parseAccessToken_invalid() {
        String token = jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 0);

        assertThatThrownBy(() -> jwtUtil.parseAccessToken(token + "x")).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtUtil.parseAccessToken("garbage")).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("getRefreshTtl은 설정 밀리초를 Duration으로 반환한다")
    void refreshTtl() {
        assertThat(jwtUtil.getRefreshTtl()).isEqualTo(Duration.ofMillis(120_000L));
    }
}
