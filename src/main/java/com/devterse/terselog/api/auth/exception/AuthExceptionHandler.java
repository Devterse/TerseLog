package com.devterse.terselog.api.auth.exception;

import com.devterse.terselog.api.common.dto.ResponseDto;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static com.devterse.terselog.api.auth.constants.AuthCode.LOGIN_FAILURE;

/**
 * 인증 과정에서 Spring Security가 던지는 예외를 인증 응답 코드로 바꾼다.
 * 공통 예외 처리({@code GlobalExceptionHandler})가 도메인 코드를 알지 않게 여기에 둔다.
 * 공통 처리의 {@code Exception} 처리보다 먼저 확인되도록 우선순위를 높인다.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class AuthExceptionHandler {

    //로그인 실패
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ResponseDto<Void>> handleBadCredentials(BadCredentialsException ex) {
        return ResponseEntity.status(LOGIN_FAILURE.getHttpStatus()).body(ResponseDto.of(LOGIN_FAILURE));
    }
}
