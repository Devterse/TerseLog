package com.devterse.terselog.api.auth.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;
import lombok.Getter;

import static com.devterse.terselog.api.auth.constants.AuthCode.*;

@Getter
public class AuthException extends CustomException {

    public AuthException(CodeData codeData) {
        super(codeData);
    }

    public static AuthException refreshTokenInvalid() {
        return new AuthException(REFRESH_TOKEN_INVALID);
    }

    public static AuthException unauthorizedAccess() {
        return new AuthException(UNAUTHORIZED_ACCESS);
    }

    public static AuthException accessDenied() {
        return new AuthException(ACCESS_DENIED);
    }

    public static AuthException loginLocked() {
        return new AuthException(LOGIN_LOCKED);
    }

    public static AuthException refreshTokenReused() {
        return new AuthException(REFRESH_TOKEN_REUSED);
    }
}
