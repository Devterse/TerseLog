package com.devterse.terselog.api.common.constant;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/*공통 응답 코드 (도메인 코드가 없는 공통 오류)*/
@Getter
@RequiredArgsConstructor
public enum ResponseCode implements CodeData {
    BAD_REQUEST("1000", HttpStatus.BAD_REQUEST, "잘못된 요청입니다."),
    VALIDATION_ERROR("1001", HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    NOT_FOUND("1002", HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다."),
    DATA_CONFLICT("1003", HttpStatus.CONFLICT, "다른 요청과 충돌했습니다. 다시 시도하세요."),
    METHOD_NOT_ALLOWED("1004", HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    UNSUPPORTED_MEDIA_TYPE("1005", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다."),
    REQUEST_BODY_TOO_LARGE("1006", HttpStatus.CONTENT_TOO_LARGE, "요청 본문이 너무 큽니다."),
    INTERNAL_ERROR("2000", HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다. 잠시 후 다시 시도하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
