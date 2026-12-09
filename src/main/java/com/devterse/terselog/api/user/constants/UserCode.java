package com.devterse.terselog.api.user.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum UserCode implements CodeData {

    USER_RETRIEVED("u000",HttpStatus.OK,"계정이 성공적으로 조회되었습니다."),
    USER_CREATED("u001",HttpStatus.CREATED, "계정이 등록되었습니다."),
    USER_NOT_FOUND("u003", HttpStatus.NOT_FOUND, "등록된 계정이 없습니다."),
    USER_UPDATED("u004", HttpStatus.OK, "계정이 수정되었습니다."),
    USER_DELETED("u006", HttpStatus.OK, "계정이 삭제되었습니다."),
    USER_NAME_DUPLICATE("u008", HttpStatus.CONFLICT, "중복된 계정 입니다."),
    USER_PW_INCORRECT("u009", HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."),
    USER_PW_UPDATED("u010",HttpStatus.OK,"비밀번호를 변경하였습니다."),
    USER_HAS_ACTIVITY("u011", HttpStatus.CONFLICT, "게시글·댓글·채팅 기록이 있는 회원은 삭제할 수 없습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
