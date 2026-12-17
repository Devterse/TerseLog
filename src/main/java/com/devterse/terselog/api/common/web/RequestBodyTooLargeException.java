package com.devterse.terselog.api.common.web;

import java.io.IOException;

/**
 * 요청 본문이 {@link RequestBodySizeLimitFilter}의 상한을 넘었을 때 본문을 읽는 쪽에 던진다.
 * Spring MVC가 본문 읽기 중의 IOException을 {@code HttpMessageNotReadableException}으로 감싸므로,
 * {@code GlobalExceptionHandler}가 원인에서 이 예외를 찾아 413으로 응답한다.
 */
public class RequestBodyTooLargeException extends IOException {

    public RequestBodyTooLargeException(long maxBytes) {
        super("요청 본문이 " + maxBytes + "바이트를 넘었습니다.");
    }
}
