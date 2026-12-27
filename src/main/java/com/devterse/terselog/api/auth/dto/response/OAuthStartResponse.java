package com.devterse.terselog.api.auth.dto.response;

import lombok.Getter;

/** 브라우저를 보낼 구글·GitHub 로그인 화면 주소 */
@Getter
public class OAuthStartResponse {

    private final String authorizationUrl;

    private OAuthStartResponse(String authorizationUrl) {
        this.authorizationUrl = authorizationUrl;
    }

    public static OAuthStartResponse of(String authorizationUrl) {
        return new OAuthStartResponse(authorizationUrl);
    }
}
