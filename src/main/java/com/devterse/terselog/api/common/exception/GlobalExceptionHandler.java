package com.devterse.terselog.api.common.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.common.dto.ValidationError;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import java.sql.SQLException;
import java.util.List;

import static com.devterse.terselog.api.auth.constants.AuthCode.LOGIN_FAILURE;
import static com.devterse.terselog.api.common.constant.ResponseCode.*;
import static com.devterse.terselog.api.image.constants.ImageCode.IMAGE_TOO_LARGE;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // MariaDB ER_CHECKREAD("Record has changed since last read"). 11.6+ 기본값인 innodb_snapshot_isolation=ON에서
    // 트랜잭션이 읽은 뒤 다른 트랜잭션이 바꾼 행을 UPDATE하면 @Version 비교보다 먼저 이 오류가 난다
    private static final int MARIADB_RECORD_CHANGED_ERROR = 1020;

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
        return ResponseEntity.status(VALIDATION_ERROR.getHttpStatus()).body(ResponseDto.of(VALIDATION_ERROR, errors));
    }

    //요청 값 형식 오류 (타입 불일치)
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ResponseDto<Void>> handleBadRequest(MethodArgumentTypeMismatchException ex) {
        log.warn(ex.getMessage());
        return toResponse(BAD_REQUEST);
    }

    //JSON 파싱 실패. 예외 메시지에 요청 본문 일부(비밀번호 등)가 담길 수 있어 고정 문구와 원인 예외 클래스명만 남긴다
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ResponseDto<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        Throwable cause = ex.getMostSpecificCause();
        log.warn("[{}] 요청 본문을 읽을 수 없습니다: {}", BAD_REQUEST.getCode(), cause.getClass().getSimpleName());
        return toResponse(BAD_REQUEST);
    }

    //업로드 파일이 spring.servlet.multipart.max-file-size(또는 max-request-size)를 넘음
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ResponseDto<Void>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        log.warn("[{}] {}", IMAGE_TOO_LARGE.getCode(), ex.getMessage());
        return toResponse(IMAGE_TOO_LARGE);
    }

    //multipart 요청이 아니거나 형식이 깨진 업로드 요청
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ResponseDto<Void>> handleMultipart(MultipartException ex) {
        log.warn(ex.getMessage());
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
        if (ex.getMostSpecificCause() instanceof SQLException sqlEx && sqlEx.getErrorCode() == MARIADB_RECORD_CHANGED_ERROR) {
            return handleDataConflict(ex);
        }
        return handleException(ex);
    }

    //로그인 실패
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ResponseDto<Void>> handleBadCredentials(BadCredentialsException ex) {
        return toResponse(LOGIN_FAILURE);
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
        log.error(ex.getMessage(), ex);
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

    private ResponseEntity<ResponseDto<Void>> toResponse(CodeData codeData) {
        return ResponseEntity.status(codeData.getHttpStatus()).body(ResponseDto.of(codeData));
    }
}
