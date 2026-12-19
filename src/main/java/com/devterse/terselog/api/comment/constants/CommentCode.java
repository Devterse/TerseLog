package com.devterse.terselog.api.comment.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum CommentCode implements CodeData {

    COMMENT_RETRIEVED("c000",HttpStatus.OK,"댓글이 성공적으로 조회되었습니다."),
    COMMENT_CREATED("c001", HttpStatus.CREATED, "댓글이 등록되었습니다."),
    COMMENT_NOT_FOUND("c003", HttpStatus.NOT_FOUND, "등록된 댓글이 없습니다."),
    COMMENT_UPDATED("c004", HttpStatus.OK, "댓글이 수정되었습니다."),
    COMMENT_DELETED("c006", HttpStatus.OK, "댓글이 삭제되었습니다."),
    COMMENT_UPDATE_FORBIDDEN("c008", HttpStatus.FORBIDDEN, "댓글을 수정할 권한이 없습니다."),
    COMMENT_DELETE_FORBIDDEN("c009", HttpStatus.FORBIDDEN, "댓글을 삭제할 권한이 없습니다."),
    COMMENT_CREATE_RATE_LIMITED("c010", HttpStatus.TOO_MANY_REQUESTS, "댓글을 너무 자주 등록했습니다. 잠시 후 다시 시도하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
