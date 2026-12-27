package com.devterse.terselog.api.auth.dto.response;

import lombok.Getter;

/**
 * 소셜 로그인 결과. 로그인됐으면 accessToken만, 처음 온 사람이면 signupToken과 email만 있다.
 */
@Getter
public class OAuthLoginResponse {

    private final String accessToken;
    private final String signupToken;
    private final String email;   // 가입할 이메일(본인 확인용 표시)

    private OAuthLoginResponse(String accessToken, String signupToken, String email) {
        this.accessToken = accessToken;
        this.signupToken = signupToken;
        this.email = email;
    }

    public static OAuthLoginResponse loggedIn(AuthResponse auth) {
        return new OAuthLoginResponse(auth.getAccessToken(), null, null);
    }

    public static OAuthLoginResponse signupRequired(String signupToken, String email) {
        return new OAuthLoginResponse(null, signupToken, email);
    }
}
