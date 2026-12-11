package com.devterse.terselog.api.post.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;
import static com.devterse.terselog.api.post.constants.PostCode.*;

public class PostException extends CustomException {
    public PostException(CodeData codeData) {
        super(codeData);
    }

    public static PostException notFound() {
        return new PostException(POST_NOT_FOUND);
    }

    public static PostException updateForbidden() {
        return new PostException(POST_UPDATE_FORBIDDEN);
    }
    public static PostException deleteForbidden() {
        return new PostException(POST_DELETE_FORBIDDEN);
    }
}
