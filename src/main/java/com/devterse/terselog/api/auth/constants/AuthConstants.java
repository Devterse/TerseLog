package com.devterse.terselog.api.auth.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

/** auth의 여러 클래스가 함께 쓰는 값만 둔다. 한 클래스만 쓰는 값(Redis 키, JWT 클레임 이름 등)은 그 클래스 안에 둔다 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuthConstants {
    // Refresh Token 쿠키 이름
    public static final String REFRESH_TOKEN = "refreshToken";

    // 소셜 로그인 state 쿠키 이름
    public static final String OAUTH_STATE = "oauthState";

    // OneTimeTokens로 만든 값(메일 링크의 토큰, 소셜 로그인 state)을 돌려받는 요청의 길이 상한. 발급 값은 43자(Base64URL 256비트)이고,
    // 상한은 큰 입력을 해시하지 않게 하는 여유값이다
    public static final int ONE_TIME_TOKEN_MAX_LENGTH = 100;

    // 메일 링크의 프론트 페이지 주소 형식(app.password-reset.link-base, app.email-verification.link-base 공용).
    // scheme://host[:port]/경로. 쿼리·조각이 있으면 ?token= 을 붙일 수 없으므로 거부한다
    public static final Pattern MAIL_LINK_BASE_PATTERN = Pattern.compile("^https?://[A-Za-z0-9.-]+(:\\d{1,5})?(/[^?#\\s]*)?$");
}
