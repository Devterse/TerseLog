package com.devterse.terselog.api.auth.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuthConstants {
    // Cookie names
    public static final String REFRESH_TOKEN = "refreshToken";

    // 인증 API 경로(AuthController). Refresh Token 쿠키는 이 경로(/refresh, /logout)에만 전달되게 Path로 쓴다
    public static final String AUTH_BASE_PATH = "/api/v1/auth";

    // 소셜 로그인 API 경로. state 쿠키는 이 경로에만 전달된다
    public static final String OAUTH_BASE_PATH = AUTH_BASE_PATH + "/oauth";
    public static final String OAUTH_STATE = "oauthState";

    // JWT Claims
    public static final String USER_ID = "userId";
    public static final String ROLES = "roles";
    public static final String TOKEN_VERSION = "tokenVersion";

    // 소셜 로그인 가입 토큰의 클레임
    public static final String OAUTH_PROVIDER = "oauthProvider";
    public static final String OAUTH_EMAIL = "oauthEmail";

    // Spring Security 권한 접두사
    public static final String ROLE_PREFIX = "ROLE_";

    // Header
    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";  // 공백 주의!

    // 일회용 토큰(비밀번호 재설정·이메일 인증) 확인 요청의 길이 상한. 발급 토큰은 43자(Base64URL 256비트)이고,
    // 상한은 큰 입력을 해시하지 않게 하는 여유값이다
    public static final int ONE_TIME_TOKEN_MAX_LENGTH = 100;

    // 구글·GitHub가 주는 코드와 우리가 만드는 가입 토큰(이메일 255자가 들어간 JWT)의 길이 상한
    public static final int OAUTH_CODE_MAX_LENGTH = 2000;
    public static final int OAUTH_SIGNUP_TOKEN_MAX_LENGTH = 2000;

    // Redis Key Prefix
    public static final String REDIS_REFRESH_TOKEN_PREFIX = "refresh:";         // refresh:{SHA-256(token) hex} -> "{userId}:{tokenVersion}:{세션 시작 epoch초}"
    public static final String REDIS_USED_REFRESH_TOKEN_PREFIX = "refresh:used:"; // refresh:used:{SHA-256(token) hex} -> "{폐기 epoch밀리초}:{토큰 값}" (로테이션으로 폐기된 토큰, 재사용 탐지·grace 안 재발급용)
    public static final String REDIS_ENDED_SESSION_PREFIX = "refresh:ended:";   // refresh:ended:{userId}:{세션 시작 epoch초} -> "1" (로그아웃한 세션, TTL = app.jwt.refresh-reuse-grace)
    public static final String REDIS_USER_REFRESH_TOKENS_PREFIX = "refresh:user:"; // refresh:user:{userId} -> Set<SHA-256(token) hex>
    public static final String REDIS_LOGIN_FAILURE_USER_PREFIX = "login:fail:user:"; // login:fail:user:{userId}:ip:{ip} -> 로그인 시도 횟수
    public static final String REDIS_LOGIN_FAILURE_EMAIL_PREFIX = "login:fail:email:"; // login:fail:email:{이메일(앞뒤 공백 제거·소문자) SHA-256}:ip:{ip} -> 없는 회원의 시도 횟수
    public static final String REDIS_LOGIN_FAILURE_IP_SEGMENT = ":ip:";
    public static final String REDIS_LOGIN_FAILURE_IP_PREFIX = "login:fail:ip:"; // login:fail:ip:{ip} -> 같은 IP의 모든 계정 로그인 실패 합계
    public static final String REDIS_PASSWORD_RESET_TOKEN_PREFIX = "pwreset:token:"; // pwreset:token:{SHA-256(token) hex} -> "{userId}:{tokenVersion}:{이메일(앞뒤 공백 제거·소문자) SHA-256}" (TTL = app.password-reset.token-ttl)
    // 메일 요청 횟수 제한 키(MailRequestRateLimiter, common RateLimiter의 rate: 뒤에 붙는다).
    // 재설정·재발송은 뒤에 ip:{ip}, email:{이메일의 SHA-256(OneTimeTokens.emailHash)}가 붙는다
    public static final String RATE_PASSWORD_RESET_PREFIX = "pwreset:";
    public static final String RATE_EMAIL_VERIFICATION_PREFIX = "emailverify:";
    // 재설정·인증 메일 재발송·이메일 변경을 합친 하루 요청 수 제한 키
    public static final String RATE_MAIL_DAILY_IP_PREFIX = "mail:day:ip:";
    // 이메일 인증 토큰(SHA-256 해시) -> "{userId}:{이메일(소문자) SHA-256}". TTL = app.email-verification.token-ttl
    public static final String REDIS_EMAIL_VERIFICATION_TOKEN_PREFIX = "emailverify:token:";
    public static final String REDIS_OAUTH_STATE_PREFIX = "oauth:state:";   // 값 형식은 OAuthStateRepository
    public static final String RATE_OAUTH_IP_PREFIX = "oauth:ip:";
    public static final String REDIS_PASSWORD_CHANGE_FAILURE_USER_PREFIX = "pwchange:fail:user:"; // pwchange:fail:user:{userId} -> 비밀번호 변경의 현재 비밀번호 확인 시도 횟수

    // 메일 링크의 프론트 페이지 주소 형식(app.password-reset.link-base, app.email-verification.link-base 공용).
    // scheme://host[:port]/경로. 쿼리·조각이 있으면 ?token= 을 붙일 수 없으므로 거부한다
    public static final Pattern MAIL_LINK_BASE_PATTERN = Pattern.compile("^https?://[A-Za-z0-9.-]+(:\\d{1,5})?(/[^?#\\s]*)?$");

}
