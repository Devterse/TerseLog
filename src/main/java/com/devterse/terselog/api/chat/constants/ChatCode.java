package com.devterse.terselog.api.chat.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ChatCode implements CodeData {

    CHAT_ROOMS_RETRIEVED("ch000", HttpStatus.OK, "채팅방 목록이 조회되었습니다."),
    CHAT_ROOM_CREATED("ch001", HttpStatus.CREATED, "채팅방이 생성되었습니다."),
    CHAT_ROOM_NOT_FOUND("ch002", HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다."),
    CHAT_ACCESS_DENIED("ch003", HttpStatus.FORBIDDEN, "채팅방에 접근할 권한이 없습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
