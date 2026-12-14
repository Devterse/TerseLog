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

    // 게시판의 글쓰기 권한(BoardWritePermission)이 없음. 등록과 다른 게시판으로 옮기는 수정에 쓴다
    public static PostException writeForbidden() {
        return new PostException(POST_WRITE_FORBIDDEN);
    }

    public static PostException updateForbidden() {
        return new PostException(POST_UPDATE_FORBIDDEN);
    }
    public static PostException deleteForbidden() {
        return new PostException(POST_DELETE_FORBIDDEN);
    }
}
