package com.devterse.terselog.api.common.dto;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.trace.TraceIdFilter;
import lombok.Getter;
import lombok.ToString;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;


@Getter
@ToString
public class ResponseDto<T> {

    private final boolean success;
    private final int status;
    private final String code;
    private final String message;
    private final T data;
    /**
     * 요청 추적 ID(응답 헤더 X-Trace-Id와 같은 값). HTTP 요청의 응답이면 항상 있다.
     * 사용자가 오류를 신고할 때 이 값으로 그 요청의 로그를 찾는다.
     */
    private final String traceId;

    public ResponseDto(CodeData codeData, T data) {
        this.success = codeData.getHttpStatus().is2xxSuccessful();
        this.status = codeData.getHttpStatus().value();
        this.code = codeData.getCode();
        this.message = codeData.getMessage();
        this.data = data;
        this.traceId = MDC.get(TraceIdFilter.MDC_KEY);
    }

    public static <T> ResponseDto<T> of(CodeData codeData, T data) {
        return new ResponseDto<>(codeData, data);
    }

    public static ResponseDto<Void> of(CodeData codeData) {
        return new ResponseDto<>(codeData, null);
    }

    /**
     * 이 응답의 status로 HTTP 상태를 정한 {@link ResponseEntity}를 만든다.
     * HTTP 상태와 본문 status가 응답 코드({@link CodeData}의 httpStatus) 한 곳에서만 나오게 한다
     * (컨트롤러가 상태를 따로 정하면 두 값이 어긋날 수 있다).
     */
    public ResponseEntity<ResponseDto<T>> toResponseEntity() {
        return ResponseEntity.status(status).body(this);
    }

}
