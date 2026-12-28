package com.devterse.terselog.api.user.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;

import static com.devterse.terselog.api.user.constants.UserCode.*;

public class UserException extends CustomException {
    public UserException(CodeData codeData) {
        super(codeData);
    }

    public static UserException notFound() {
        return new UserException(USER_NOT_FOUND);
    }

    public static UserException emailDuplicate() {
        return new UserException(USER_EMAIL_DUPLICATE);
    }
    public static UserException passwordIncorrect() {
        return new UserException(USER_PW_INCORRECT);
    }

    public static UserException passwordNotSet() {
        return new UserException(USER_PW_NOT_SET);
    }

    public static UserException nicknameDuplicate() {
        return new UserException(USER_NICKNAME_DUPLICATE);
    }

    public static UserException nicknameReserved() {
        return new UserException(USER_NICKNAME_RESERVED);
    }

    public static UserException passwordChangeLocked() {
        return new UserException(USER_PW_CHANGE_LOCKED);
    }

    public static UserException selfRoleChange() {
        return new UserException(USER_ROLE_SELF_CHANGE);
    }

    public static UserException lastAdmin() {
        return new UserException(USER_LAST_ADMIN);
    }


    public static UserException joinRateLimited() {
        return new UserException(USER_JOIN_RATE_LIMITED);
    }
}
