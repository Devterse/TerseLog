package com.devterse.terselog.api.post.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum PostCode implements CodeData {

    POST_RETRIEVED("p000",HttpStatus.OK,"게시글이 성공적으로 조회되었습니다."),
    POST_CREATED("p001",HttpStatus.CREATED, "게시글이 등록되었습니다."),
    POST_NOT_FOUND("p003", HttpStatus.NOT_FOUND, "등록된 게시글이 없습니다."),
    POST_WRITE_FORBIDDEN("p012", HttpStatus.FORBIDDEN, "이 게시판에 글을 쓸 권한이 없습니다."),
    POST_UPDATED("p004", HttpStatus.OK, "게시글이 수정되었습니다."),
    POST_DELETED("p006", HttpStatus.OK, "게시글이 삭제되었습니다."),
    POST_UPDATE_FORBIDDEN("p008", HttpStatus.FORBIDDEN, "게시글을 수정할 권한이 없습니다."),
    POST_DELETE_FORBIDDEN("p009", HttpStatus.FORBIDDEN, "게시글을 삭제할 권한이 없습니다."),
    POST_LIKED("p010", HttpStatus.OK, "게시글에 좋아요를 눌렀습니다."),
    POST_UNLIKED("p011", HttpStatus.OK, "게시글 좋아요를 취소했습니다."),
    POST_CREATE_RATE_LIMITED("p013", HttpStatus.TOO_MANY_REQUESTS, "게시글을 너무 자주 등록했습니다. 잠시 후 다시 시도하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
