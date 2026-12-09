package com.devterse.terselog.api.common.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.FieldError;

@Getter
@RequiredArgsConstructor
public class ValidationError {
    // 타입 변환 실패(enum·숫자 형식 오류 등)의 기본 메시지에는 내부 클래스명이 들어 있으므로 고정 메시지로 바꾼다
    public static final String BINDING_FAILURE_MESSAGE = "요청 값의 형식이 올바르지 않습니다.";

    private final String field;
    private final String message;

    public static ValidationError of(FieldError fieldError) {
        String message = fieldError.isBindingFailure() ? BINDING_FAILURE_MESSAGE : fieldError.getDefaultMessage();
        return new ValidationError(fieldError.getField(), message);
    }

}