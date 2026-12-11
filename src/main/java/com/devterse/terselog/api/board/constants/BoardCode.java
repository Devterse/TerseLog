package com.devterse.terselog.api.board.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum BoardCode implements CodeData {

    BOARD_RETRIEVED("b000",HttpStatus.OK,"게시판이 성공적으로 조회되었습니다."),
    BOARD_CREATED("b001",HttpStatus.CREATED, "게시판이 등록되었습니다."),
    BOARD_NOT_FOUND("b003", HttpStatus.NOT_FOUND, "등록된 게시판이 없습니다."),
    BOARD_UPDATED("b004", HttpStatus.OK, "게시판이 수정되었습니다."),
    BOARD_DELETED("b006", HttpStatus.OK, "게시판이 삭제되었습니다."),
    BOARD_NAME_DUPLICATE("b008", HttpStatus.CONFLICT, "중복된 게시판 이름입니다."),
    BOARD_HAS_POSTS("b009", HttpStatus.CONFLICT, "게시글이 있는 게시판은 삭제할 수 없습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
