package com.devterse.terselog.api.common.dto;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.ToString;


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

}
