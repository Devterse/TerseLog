package com.devterse.terselog.api.common.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;

@Getter
public class CustomException extends RuntimeException{

    private final CodeData codeData;

    public CustomException(CodeData codeData) {
        super(codeData.getMessage());
        this.codeData = codeData;
    }

    public static CustomException of(CodeData codeData) {
        return new CustomException(codeData);
    }

}
