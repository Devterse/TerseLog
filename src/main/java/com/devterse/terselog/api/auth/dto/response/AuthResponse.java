package com.devterse.terselog.api.auth.dto.response;

import lombok.Getter;

@Getter
public class AuthResponse {
    private final String accessToken;

    private AuthResponse(String accessToken) {
        this.accessToken = accessToken;
    }

    public static AuthResponse of(String accessToken) {
        return new AuthResponse(accessToken);
    }

}
