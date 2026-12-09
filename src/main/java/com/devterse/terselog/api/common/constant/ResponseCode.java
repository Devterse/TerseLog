package com.devterse.terselog.api.common.constant;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/*공통 응답 코드 (도메인 코드가 없는 공통 오류)*/
@Getter
@RequiredArgsConstructor
public enum ResponseCode implements CodeData {
    BAD_REQUEST("1000", HttpStatus.BAD_REQUEST, "Bad request"),
    VALIDATION_ERROR("1001", HttpStatus.BAD_REQUEST, "Validation error"),
    NOT_FOUND("1002", HttpStatus.NOT_FOUND, "Not found"),
    DATA_CONFLICT("1003", HttpStatus.CONFLICT, "Data conflict"),
    METHOD_NOT_ALLOWED("1004", HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    UNSUPPORTED_MEDIA_TYPE("1005", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    INTERNAL_ERROR("2000", HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
