package com.devterse.terselog.api.auth.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** auth의 여러 클래스가 함께 쓰는 값만 둔다. 한 클래스만 쓰는 값(Redis 키, JWT 클레임 이름 등)은 그 클래스 안에 둔다 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuthConstants {
    // Refresh Token 쿠키 이름
    public static final String REFRESH_TOKEN = "refreshToken";

    // 소셜 로그인 state 쿠키 이름
    public static final String OAUTH_STATE = "oauthState";

    // TokenHashUtil로 만든 값(메일 링크의 토큰, 소셜 로그인 state)을 돌려받는 요청의 길이 상한. 발급 값은 43자(Base64URL 256비트)이고,
    // 상한은 큰 입력을 해시하지 않게 하는 여유값이다
    public static final int ONE_TIME_TOKEN_MAX_LENGTH = 100;
}
