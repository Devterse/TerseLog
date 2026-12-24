package com.devterse.terselog.support;

import com.devterse.terselog.api.auth.jwt.JwtProperties;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;

/** JWT 테스트용 헬퍼. 테스트 전용 임의 키를 사용한다. */
public final class JwtTestSupport {

    private JwtTestSupport() {
    }

    public static final SecretKey KEY = Jwts.SIG.HS256.key().build();

    public static JwtUtil jwtUtil() {
        String secret = Base64.getEncoder().encodeToString(KEY.getEncoded());
        return new JwtUtil(new JwtProperties(secret, Duration.ofSeconds(60), Duration.ofSeconds(120), Duration.ofDays(30), Duration.ofSeconds(10)));
    }

    /** userId 클레임 없이 subject만 있는 토큰 (구버전 토큰 가정) */
    public static String tokenWithoutUserId(String username) {
        return Jwts.builder().subject(username).expiration(new Date(System.currentTimeMillis() + 60_000L))
                .signWith(KEY).compact();
    }

    /** tokenVersion 클레임 없이 userId만 있는 토큰 (버전 도입 이전 토큰 가정) */
    public static String tokenWithoutVersion(Long userId, String username) {
        return Jwts.builder().subject(username).claim("userId", userId)
                .expiration(new Date(System.currentTimeMillis() + 60_000L)).signWith(KEY).compact();
    }

    public static String expiredToken(Long userId, String username) {
        return Jwts.builder().subject(username).claim("userId", userId)
                .expiration(new Date(System.currentTimeMillis() - 1_000L)).signWith(KEY).compact();
    }

    /** exp 없이 userId·tokenVersion은 있는 토큰. 주어진 키로 서명한다(통합 테스트는 앱의 키를 넘긴다) */
    public static String tokenWithoutExp(Long userId, String username, int tokenVersion, SecretKey key) {
        return Jwts.builder().subject(username).claim("userId", userId).claim("tokenVersion", tokenVersion)
                .signWith(key).compact();
    }
}
