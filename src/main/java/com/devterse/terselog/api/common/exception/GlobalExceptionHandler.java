package com.devterse.terselog.api.common.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.common.dto.ValidationError;
import com.devterse.terselog.api.common.web.RequestBodyTooLargeException;
import lombok.extern.slf4j.Slf4j;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;

import java.util.List;

import static com.devterse.terselog.api.common.constant.ResponseCode.*;

/**
 * 모든 도메인에 공통인 예외 처리. 도메인 응답 코드는 알지 않는다(계층표: common은 다른 패키지를 의존하지 않음).
 * 도메인 코드가 필요한 프레임워크 예외는 그 도메인의 처리기가 우선순위를 높여 먼저 처리한다
 * (로그인 실패 → {@code AuthExceptionHandler}, 업로드 크기 초과 → {@code ImageExceptionHandler}).
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    //비즈니스 예외 (의도된 예외이므로 스택트레이스 없이 기록)
    @ExceptionHandler(CustomException.class)
    public ResponseEntity<ResponseDto<Void>> handleCustomException(CustomException ex) {
        log.warn("[{}] {}", ex.getCodeData().getCode(), ex.getMessage());
        return toResponse(ex.getCodeData());
    }

    //@Valid 검증 실패
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ResponseDto<List<ValidationError>>> handleValidation(MethodArgumentNotValidException ex) {
        List<ValidationError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(ValidationError::of)
                .toList();
        return ResponseDto.of(VALIDATION_ERROR, errors).toResponseEntity();
    }

    //요청 값 형식 오류 (타입 불일치). 예외 메시지에 입력값이 담기므로 파라미터 이름과 기대 타입만 남긴다
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ResponseDto<Void>> handleBadRequest(MethodArgumentTypeMismatchException ex) {
        Class<?> requiredType = ex.getRequiredType();
        log.warn("[{}] 요청 값 형식 오류: parameter={}, requiredType={}", BAD_REQUEST.getCode(), ex.getName(),
                requiredType == null ? null : requiredType.getSimpleName());
        return toResponse(BAD_REQUEST);
    }

    //JSON 파싱 실패. 예외 메시지에 요청 본문 일부(비밀번호 등)가 담길 수 있어 고정 문구와 원인 예외 클래스명만 남긴다.
    //본문 크기 상한 초과(RequestBodySizeLimitFilter)는 본문 읽기 오류로 감싸져 오므로 원인을 보고 413으로 응답한다
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ResponseDto<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        if (isBodyTooLarge(ex)) {
            log.warn("[{}] 요청 본문 크기 상한 초과", REQUEST_BODY_TOO_LARGE.getCode());
            return toResponse(REQUEST_BODY_TOO_LARGE);
        }
        Throwable cause = ex.getMostSpecificCause();
        log.warn("[{}] 요청 본문을 읽을 수 없습니다: {}", BAD_REQUEST.getCode(), cause.getClass().getSimpleName());
        return toResponse(BAD_REQUEST);
    }

    //multipart 요청이 아니거나 형식이 깨진 업로드 요청. 고정 문구와 원인 예외 클래스명만 남긴다
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ResponseDto<Void>> handleMultipart(MultipartException ex) {
        log.warn("[{}] 업로드 요청을 읽을 수 없습니다: {}", BAD_REQUEST.getCode(), ex.getMostSpecificCause().getClass().getSimpleName());
        return toResponse(BAD_REQUEST);
    }

    //쿼리 문자열의 퍼센트 인코딩이 깨진 요청(?keyValue=%zz). Tomcat이 파라미터를 읽을 때 던지며 Spring 예외가 아니라 따로 받는다.
    //예외 메시지에 입력값이 담기므로 고정 문구만 남긴다
    @ExceptionHandler(InvalidParameterException.class)
    public ResponseEntity<ResponseDto<Void>> handleInvalidParameter(InvalidParameterException ex) {
        log.warn("[{}] 요청 파라미터를 읽을 수 없습니다: {}", BAD_REQUEST.getCode(), ex.getClass().getSimpleName());
        return toResponse(BAD_REQUEST);
    }

    //동시 요청 충돌 (unique 중복 등 DB 제약 위반, @Version 낙관적 락 실패, 데드락·락 대기 시간 초과). DB 상세는 응답에 노출하지 않는다.
    //DB 오류 메시지에는 입력값("Duplicate entry '이메일'" 등)이 담기므로 로그에는 예외 클래스명·제약 이름·SQL 오류 코드만 남긴다
    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    public ResponseEntity<ResponseDto<Void>> handleDataConflict(DataAccessException ex) {
        log.warn("[{}] 데이터 충돌: {}", DATA_CONFLICT.getCode(), DataConflictLogs.describe(ex));
        return toResponse(DATA_CONFLICT);
    }

    //Hibernate·Spring이 분류하지 못한 JPA 예외. MariaDB의 동시 수정 충돌만 409로, 나머지는 500으로 응답한다
    @ExceptionHandler(JpaSystemException.class)
    public ResponseEntity<ResponseDto<Void>> handleJpaSystemException(JpaSystemException ex) {
        if (DataConflictLogs.isRecordChanged(ex)) {
            return handleDataConflict(ex);
        }
        return handleException(ex);
    }

    //그 외 예외
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ResponseDto<Void>> handleException(Exception ex) {
        // 404(없는 경로), 405(메서드 불일치), 415(Content-Type 불일치) 등 Spring MVC 표준 4xx 예외.
        // 응답 코드의 상태로 응답해 본문 status와 HTTP 상태를 맞춘다
        if (ex instanceof ErrorResponse errorResponse && errorResponse.getStatusCode().is4xxClientError()) {
            // 405의 Allow 등 예외가 지정한 헤더를 유지한다
            CodeData codeData = toClientErrorCode(errorResponse.getStatusCode());
            return ResponseEntity.status(codeData.getHttpStatus())
                    .headers(errorResponse.getHeaders())
                    .body(ResponseDto.of(codeData));
        }
        // 로그 줄은 고정 문구 + 클래스명으로 남긴다(예전처럼 메시지를 한 줄 더 찍지 않음). 진단을 위해 예외 객체를 넘기므로
        // 스택 첫 줄·Caused by에는 예외 메시지가 그대로 남는다(500은 원인 파악이 우선)
        log.error("[{}] 처리되지 않은 예외: {}", INTERNAL_ERROR.getCode(), ex.getClass().getName(), ex);
        return toResponse(INTERNAL_ERROR);
    }

    // 대응하는 공통 코드가 없는 4xx는 400(BAD_REQUEST)으로 응답한다
    private CodeData toClientErrorCode(HttpStatusCode status) {
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return NOT_FOUND;
        }
        if (status.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED)) {
            return METHOD_NOT_ALLOWED;
        }
        if (status.isSameCodeAs(HttpStatus.UNSUPPORTED_MEDIA_TYPE)) {
            return UNSUPPORTED_MEDIA_TYPE;
        }
        return BAD_REQUEST;
    }

    private static boolean isBodyTooLarge(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof RequestBodyTooLargeException) {
                return true;
            }
        }
        return false;
    }

    private ResponseEntity<ResponseDto<Void>> toResponse(CodeData codeData) {
        return ResponseDto.of(codeData).toResponseEntity();
    }
}
