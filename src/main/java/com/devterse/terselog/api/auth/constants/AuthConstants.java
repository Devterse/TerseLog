package com.devterse.terselog.api.auth.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuthConstants {
    // Cookie names
    public static final String REFRESH_TOKEN = "refreshToken";

    // 인증 API 경로(AuthController). Refresh Token 쿠키는 이 경로(/refresh, /logout)에만 전달되게 Path로 쓴다
    public static final String AUTH_BASE_PATH = "/api/v1/auth";
    // Path 축소 전에 발급한 쿠키의 Path. 로그인·갱신·로그아웃 때 이 Path의 삭제 쿠키도 보낸다(전환용, Refresh TTL이 지나면 제거 가능)
    public static final String LEGACY_REFRESH_TOKEN_COOKIE_PATH = "/";

    // JWT Claims (USER_ID, TOKEN_VERSION은 WebSocket 세션 속성 키로도 사용)
    public static final String USER_ID = "userId";
    public static final String ROLES = "roles";
    public static final String TOKEN_VERSION = "tokenVersion";

    // Spring Security 권한 접두사
    public static final String ROLE_PREFIX = "ROLE_";

    // Header
    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";  // 공백 주의!

    // Redis Key Prefix
    public static final String REDIS_REFRESH_TOKEN_PREFIX = "refresh:";         // refresh:{token} -> "{userId}:{tokenVersion}:{세션 시작 epoch초}"
    public static final String REDIS_USED_REFRESH_TOKEN_PREFIX = "refresh:used:"; // refresh:used:{token} -> "{userId}:{폐기 epoch밀리초}" (로테이션으로 폐기된 토큰, 재사용 탐지용)
    public static final String REDIS_USER_REFRESH_TOKENS_PREFIX = "refresh:user:"; // refresh:user:{userId} -> Set<token>
    public static final String REDIS_LOGIN_FAILURE_USER_PREFIX = "login:fail:user:"; // login:fail:user:{userId}:ip:{ip} -> 로그인 시도 횟수
    public static final String REDIS_LOGIN_FAILURE_NAME_PREFIX = "login:fail:name:"; // login:fail:name:{정규화한 username}:ip:{ip} -> 없는 회원의 시도 횟수
    public static final String REDIS_LOGIN_FAILURE_IP_SEGMENT = ":ip:";
    public static final String REDIS_LOGIN_FAILURE_IP_PREFIX = "login:fail:ip:"; // login:fail:ip:{ip} -> 같은 IP의 모든 아이디 로그인 실패 합계
    public static final String REDIS_PASSWORD_CHANGE_FAILURE_USER_PREFIX = "pwchange:fail:user:"; // pwchange:fail:user:{userId} -> 비밀번호 변경의 현재 비밀번호 확인 시도 횟수

}
