package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.support.JwtTestSupport;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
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

    @Test
    @DisplayName("parseAccessTokenWithExpiry는 클레임과 만료 시각(exp, 초 단위)을 함께 반환한다")
    void parseAccessTokenWithExpiry() {
        Instant before = Instant.now();
        String token = jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 3);

        JwtUtil.ExpiringAccessToken result = jwtUtil.parseAccessTokenWithExpiry(token);

        assertThat(result.claims()).isEqualTo(new JwtUtil.AccessTokenClaims(7L, 3));
        // 테스트 설정의 Access 만료는 60초. JWT exp는 초 단위로 내림된다
        assertThat(result.expiresAt()).isBetween(before.plusSeconds(58), Instant.now().plusSeconds(61));
    }

    @Test
    @DisplayName("parseAccessTokenWithExpiry도 만료·위조·클레임 누락 토큰을 JwtException으로 거부한다")
    void parseAccessTokenWithExpiry_invalid() {
        String token = jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 0);

        assertThatThrownBy(() -> jwtUtil.parseAccessTokenWithExpiry(JwtTestSupport.expiredToken(1L, "a")))
                .isInstanceOf(ExpiredJwtException.class);
        assertThatThrownBy(() -> jwtUtil.parseAccessTokenWithExpiry(token + "x")).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtUtil.parseAccessTokenWithExpiry(JwtTestSupport.tokenWithoutVersion(7L, "alice")))
                .isInstanceOf(MalformedJwtException.class);
        assertThatThrownBy(() -> jwtUtil.parseAccessTokenWithExpiry(JwtTestSupport.tokenWithoutUserId("alice")))
                .isInstanceOf(MalformedJwtException.class);
    }

    @Test
    @DisplayName("exp 클레임이 없는 토큰은 parseAccessTokenWithExpiry에서 MalformedJwtException")
    void parseAccessTokenWithExpiry_missingExp() {
        String noExp = io.jsonwebtoken.Jwts.builder().subject("alice").claim("userId", 7L).claim("tokenVersion", 0)
                .signWith(JwtTestSupport.KEY).compact();

        assertThat(jwtUtil.parseAccessToken(noExp).userId()).isEqualTo(7L);
        assertThatThrownBy(() -> jwtUtil.parseAccessTokenWithExpiry(noExp)).isInstanceOf(MalformedJwtException.class);
    }
}
