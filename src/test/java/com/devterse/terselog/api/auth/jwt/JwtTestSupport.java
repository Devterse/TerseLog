package com.devterse.terselog.api.auth.jwt;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.util.Base64;
import java.util.Date;

/** JWT 테스트용 헬퍼. 테스트 전용 임의 키를 사용한다. */
final class JwtTestSupport {

    private JwtTestSupport() {
    }

    static final SecretKey KEY = Jwts.SIG.HS256.key().build();

    static JwtUtil jwtUtil() {
        String secret = Base64.getEncoder().encodeToString(KEY.getEncoded());
        return new JwtUtil(new JwtConfig(secret, 60_000L, 120_000L));
    }

    /** userId 클레임 없이 subject만 있는 토큰 (구버전 토큰 가정) */
    static String tokenWithoutUserId(String username) {
        return Jwts.builder().subject(username).expiration(new Date(System.currentTimeMillis() + 60_000L))
                .signWith(KEY).compact();
    }

    /** tokenVersion 클레임 없이 userId만 있는 토큰 (버전 도입 이전 토큰 가정) */
    static String tokenWithoutVersion(Long userId, String username) {
        return Jwts.builder().subject(username).claim("userId", userId)
                .expiration(new Date(System.currentTimeMillis() + 60_000L)).signWith(KEY).compact();
    }

    static String expiredToken(Long userId, String username) {
        return Jwts.builder().subject(username).claim("userId", userId)
                .expiration(new Date(System.currentTimeMillis() - 1_000L)).signWith(KEY).compact();
    }
}
