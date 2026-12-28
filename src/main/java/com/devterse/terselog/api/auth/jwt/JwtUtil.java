package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.oauth.OAuthProfile;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

@Component
public class JwtUtil {

    // Access Token 클레임
    private static final String USER_ID = "userId";
    private static final String TOKEN_VERSION = "tokenVersion";
    // 소셜 로그인 가입 토큰 클레임
    private static final String OAUTH_PROVIDER = "oauthProvider";
    private static final String OAUTH_EMAIL = "oauthEmail";

    private static final String BEARER_PREFIX = "Bearer ";  // 공백 주의!

    private final JwtProperties jwtProperties;
    // 파서는 불변·스레드 안전이므로 한 번 만들어 재사용한다
    private final JwtParser parser;

    public JwtUtil(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.parser = Jwts.parser().verifyWith(jwtProperties.getSecretKey()).build();
    }

    /** Access Token에서 인증에 쓰는 클레임 */
    public record AccessTokenClaims(Long userId, int tokenVersion) {
    }

    public String createAccessToken(Long userId, int tokenVersion) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))   // 이메일은 넣지 않는다(토큰은 누구나 디코드할 수 있다)
                .claim(USER_ID, userId)
                .claim(TOKEN_VERSION, tokenVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(jwtProperties.getAccessTtl())))
                .signWith(jwtProperties.getSecretKey())
                .compact();
    }

    /**
     * 토큰을 검증하고 userId·tokenVersion 클레임을 반환한다. 이메일은 바뀔 수 있으므로 토큰에 넣지 않는다.
     * 서명 불일치, 만료, 형식 오류, exp·userId·tokenVersion 클레임 누락 시 JwtException 발생
     * (jjwt는 exp가 있을 때만 만료를 검사하므로, 서명키 유출 시 무기한 토큰이 통하지 않게 exp 누락도 거부한다)
     */
    public AccessTokenClaims parseAccessToken(String token) throws JwtException {
        return toAccessTokenClaims(parseClaims(token));
    }

    /**
     * 소셜 로그인으로 처음 온 사람이 닉네임을 정하는 동안 들고 있는 가입 토큰. 이메일을 Redis에 평문으로 남기지 않으려고 서명한 토큰에 담는다
     * (토큰은 그 이메일의 주인에게만 간다). userId가 없어 Access Token으로 쓸 수 없고, Access Token은 제공자 클레임이 없어 가입에 쓸 수 없다.
     */
    public String createSignupToken(OAuthProfile profile, Duration ttl) {
        return Jwts.builder()
                .subject(profile.providerUserId())
                .claim(OAUTH_PROVIDER, profile.provider().name())
                .claim(OAUTH_EMAIL, profile.verifiedEmail())
                .expiration(Date.from(Instant.now().plus(ttl)))
                .signWith(jwtProperties.getSecretKey())
                .compact();
    }

    /** 가입 토큰을 검증한다. 서명 불일치·만료·클레임 누락이면 JwtException */
    public OAuthProfile parseSignupToken(String token) throws JwtException {
        Claims claims = parseClaims(token);
        String provider = claims.get(OAUTH_PROVIDER, String.class);
        String email = claims.get(OAUTH_EMAIL, String.class);
        if (claims.getExpiration() == null || provider == null || email == null) {
            throw new MalformedJwtException("가입 토큰의 클레임이 없습니다.");
        }
        return new OAuthProfile(OAuthProvider.valueOf(provider), claims.getSubject(), email);
    }

    private Claims parseClaims(String token) throws JwtException {
        return parser.parseSignedClaims(token).getPayload();
    }

    private AccessTokenClaims toAccessTokenClaims(Claims claims) {
        if (claims.getExpiration() == null) {
            throw new MalformedJwtException("exp 클레임이 없습니다.");
        }
        Long userId = claims.get(USER_ID, Long.class);
        Integer tokenVersion = claims.get(TOKEN_VERSION, Integer.class);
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
        if (value == null || !value.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = value.substring(BEARER_PREFIX.length());
        return token.isBlank() ? null : token;
    }
}
