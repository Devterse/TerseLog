package com.devterse.terselog.api.comment.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;

import static com.devterse.terselog.api.comment.constants.CommentCode.*;

public class CommentException extends CustomException {
    public CommentException(CodeData codeData) {
        super(codeData);
    }

    public static CommentException notFound() {
        return new CommentException(COMMENT_NOT_FOUND);
    }

    public static CommentException updateForbidden() {
        return new CommentException(COMMENT_UPDATE_FORBIDDEN);
    }
    public static CommentException deleteForbidden() {
        return new CommentException(COMMENT_DELETE_FORBIDDEN);
    }

    // 회원별 등록 횟수 제한 초과(CommentCreateRateLimiter)
    public static CommentException createRateLimited() {
        return new CommentException(COMMENT_CREATE_RATE_LIMITED);
    }

}
