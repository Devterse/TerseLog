package com.devterse.terselog.api.auth.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityCode;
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
        return new AuthException(SecurityCode.UNAUTHORIZED_ACCESS);
    }

    public static AuthException accessDenied() {
        return new AuthException(SecurityCode.ACCESS_DENIED);
    }

    public static AuthException loginLocked() {
        return new AuthException(LOGIN_LOCKED);
    }

    public static AuthException refreshTokenReused() {
        return new AuthException(REFRESH_TOKEN_REUSED);
    }

    public static AuthException passwordResetTokenInvalid() {
        return new AuthException(PASSWORD_RESET_TOKEN_INVALID);
    }

    public static AuthException passwordResetRateLimited() {
        return new AuthException(PASSWORD_RESET_RATE_LIMITED);
    }

    public static AuthException passwordResetUnavailable() {
        return new AuthException(PASSWORD_RESET_UNAVAILABLE);
    }
}
