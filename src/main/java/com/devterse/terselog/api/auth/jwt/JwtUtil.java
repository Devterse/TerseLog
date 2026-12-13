package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.UUID;

@Component
public class JwtUtil {

    private final JwtConfig jwtConfig;
    // 파서는 불변·스레드 안전이므로 한 번 만들어 재사용한다
    private final JwtParser parser;

    public JwtUtil(JwtConfig jwtConfig) {
        this.jwtConfig = jwtConfig;
        this.parser = Jwts.parser().verifyWith(jwtConfig.getSecretKey()).build();
    }

    /** Access Token에서 인증에 쓰는 클레임 */
    public record AccessTokenClaims(Long userId, int tokenVersion) {
    }

    /** 인증 클레임과 만료 시각. 연결이 유지되는 동안 만료를 다시 확인해야 하는 곳(STOMP 세션)에서 쓴다 */
    public record ExpiringAccessToken(AccessTokenClaims claims, Instant expiresAt) {
    }

    public String createAccessToken(Long userId, String username, Set<String> roles, int tokenVersion) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claim(AuthConstants.USER_ID, userId)
                .claim(AuthConstants.ROLES, roles)
                .claim(AuthConstants.TOKEN_VERSION, tokenVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(jwtConfig.getAccessTtl())))
                .signWith(jwtConfig.getSecretKey())
                .compact();
    }

    public String createRefreshToken() {
        return UUID.randomUUID().toString();
    }

    public Duration getRefreshTtl() {
        return jwtConfig.getRefreshTtl();
    }

    /**
     * 토큰을 검증하고 userId·tokenVersion 클레임을 반환한다. username은 변경될 수 있으므로 인증 식별자로 쓰지 않는다.
     * 서명 불일치, 만료, 형식 오류, userId·tokenVersion 클레임 누락 시 JwtException 발생
     */
    public AccessTokenClaims parseAccessToken(String token) throws JwtException {
        return toAccessTokenClaims(parseClaims(token));
    }

    /**
     * {@link #parseAccessToken(String)}와 같이 검증하고 만료 시각(exp)도 함께 반환한다.
     * exp 클레임이 없으면 JwtException 발생
     */
    public ExpiringAccessToken parseAccessTokenWithExpiry(String token) throws JwtException {
        Claims claims = parseClaims(token);
        Date expiration = claims.getExpiration();
        if (expiration == null) {
            throw new MalformedJwtException("exp 클레임이 없습니다.");
        }
        return new ExpiringAccessToken(toAccessTokenClaims(claims), expiration.toInstant());
    }

    private Claims parseClaims(String token) throws JwtException {
        return parser.parseSignedClaims(token).getPayload();
    }

    private AccessTokenClaims toAccessTokenClaims(Claims claims) {
        Long userId = claims.get(AuthConstants.USER_ID, Long.class);
        Integer tokenVersion = claims.get(AuthConstants.TOKEN_VERSION, Integer.class);
        if (userId == null || tokenVersion == null) {
            throw new MalformedJwtException("userId 또는 tokenVersion 클레임이 없습니다.");
        }
        return new AccessTokenClaims(userId, tokenVersion);
    }

    /**
     * "Bearer xxx" 형식의 값에서 토큰만 추출한다. 형식이 맞지 않거나 토큰이 비어 있으면 null
     * (빈 토큰은 파서가 JwtException이 아닌 IllegalArgumentException을 던지므로 여기서 걸러낸다)
     */
    public static String resolveBearer(String value) {
        if (value == null || !value.startsWith(AuthConstants.BEARER_PREFIX)) {
            return null;
        }
        String token = value.substring(AuthConstants.BEARER_PREFIX.length());
        return token.isBlank() ? null : token;
    }
}
