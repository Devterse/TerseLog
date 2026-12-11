package com.devterse.terselog.api.auth.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuthConstants {
    // Cookie names
    public static final String REFRESH_TOKEN = "refreshToken";

    // JWT Claims (USER_ID, TOKEN_VERSION은 WebSocket 세션 속성 키로도 사용)
    public static final String USER_ID = "userId";
    public static final String ROLES = "roles";
    public static final String TOKEN_VERSION = "tokenVersion";
    public static final String TOKEN = "token";

    // Spring Security 권한 접두사
    public static final String ROLE_PREFIX = "ROLE_";

    // Header
    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";  // 공백 주의!

    // Redis Key Prefix
    public static final String REDIS_REFRESH_TOKEN_PREFIX = "refresh:";         // refresh:{token} -> "{userId}:{tokenVersion}"
    public static final String REDIS_USER_REFRESH_TOKENS_PREFIX = "refresh:user:"; // refresh:user:{userId} -> Set<token>
    public static final String REDIS_LOGIN_FAILURE_PREFIX = "login:fail:";        // login:fail:{소문자 username} -> 연속 실패 횟수

}
