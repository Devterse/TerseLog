package com.devterse.terselog.api.common.dto;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.ToString;
import org.springframework.http.ResponseEntity;


@Getter
@ToString
public class ResponseDto<T> {

    private final boolean success;
    private final int status;
    private final String code;
    private final String message;
    private final T data;

    public ResponseDto(CodeData codeData, T data) {
        this.success = codeData.getHttpStatus().is2xxSuccessful();
        this.status = codeData.getHttpStatus().value();
        this.code = codeData.getCode();
        this.message = codeData.getMessage();
        this.data = data;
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
