package com.devterse.terselog.api.image.exception;

import com.devterse.terselog.api.common.dto.ResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import static com.devterse.terselog.api.image.constants.ImageCode.IMAGE_TOO_LARGE;

/**
 * 이미지 업로드에서 프레임워크가 던지는 예외를 이미지 응답 코드로 바꾼다.
 * 공통 예외 처리({@code GlobalExceptionHandler})가 도메인 코드를 알지 않게 여기에 둔다.
 * <p>
 * 업로드 크기 초과는 multipart 해석 단계(핸들러 결정 전)에서 나므로 패키지로 범위를 좁히지 않는다(좁히면 적용되지 않는다).
 * 공통 처리의 {@code Exception} 처리보다 먼저 확인되도록 우선순위를 높인다.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ImageExceptionHandler {

    //업로드 파일이 spring.servlet.multipart.max-file-size(또는 max-request-size)를 넘음
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ResponseDto<Void>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        log.warn("[{}] {}", IMAGE_TOO_LARGE.getCode(), ex.getMessage());
        return ResponseEntity.status(IMAGE_TOO_LARGE.getHttpStatus()).body(ResponseDto.of(IMAGE_TOO_LARGE));
    }
}
