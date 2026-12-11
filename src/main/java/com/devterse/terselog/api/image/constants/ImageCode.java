package com.devterse.terselog.api.image.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ImageCode implements CodeData {

    IMAGE_UPLOADED("i001", HttpStatus.CREATED, "이미지가 업로드되었습니다."),
    IMAGE_EMPTY("i010", HttpStatus.BAD_REQUEST, "업로드할 이미지 파일이 없습니다."),
    IMAGE_UNSUPPORTED_TYPE("i011", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "JPEG, PNG, GIF, WEBP 이미지만 업로드할 수 있습니다."),
    IMAGE_TOO_LARGE("i012", HttpStatus.PAYLOAD_TOO_LARGE, "이미지 파일이 너무 큽니다."),
    IMAGE_UPLOAD_FAILED("i013", HttpStatus.INTERNAL_SERVER_ERROR, "이미지를 저장하지 못했습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
