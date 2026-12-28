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

    // 회원별 등록 횟수 제한 초과(PostCreateRateLimiter)
    public static PostException createRateLimited() {
        return new PostException(POST_CREATE_RATE_LIMITED);
    }

    // 없거나 남의 임시저장
    public static PostException draftNotFound() {
        return new PostException(POST_DRAFT_NOT_FOUND);
    }

    // 회원 한 명의 임시저장 개수 한도(PostDraft.MAX_PER_USER) 초과
    public static PostException draftLimitExceeded() {
        return new PostException(POST_DRAFT_LIMIT_EXCEEDED);
    }
}
