package com.devterse.terselog.api.image.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ImageCode implements CodeData {

    IMAGE_UPLOADED("i001", HttpStatus.CREATED, "이미지가 업로드되었습니다."),
    IMAGE_DELETED("i002", HttpStatus.OK, "이미지가 삭제되었습니다."),
    IMAGE_EMPTY("i010", HttpStatus.BAD_REQUEST, "업로드할 이미지 파일이 없습니다."),
    IMAGE_UNSUPPORTED_TYPE("i011", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "JPEG, PNG 이미지만 업로드할 수 있습니다."),
    IMAGE_TOO_LARGE("i012", HttpStatus.CONTENT_TOO_LARGE, "이미지 파일이 너무 큽니다."),
    IMAGE_UPLOAD_FAILED("i013", HttpStatus.INTERNAL_SERVER_ERROR, "이미지를 저장하지 못했습니다."),
    IMAGE_INVALID("i014", HttpStatus.BAD_REQUEST, "이미지 파일을 읽을 수 없습니다."),
    IMAGE_TOO_MANY_PIXELS("i015", HttpStatus.CONTENT_TOO_LARGE, "이미지 해상도가 너무 큽니다."),
    IMAGE_DAILY_LIMIT_EXCEEDED("i016", HttpStatus.TOO_MANY_REQUESTS, "업로드 한도를 초과했습니다. 잠시 후 다시 시도하세요."),
    IMAGE_PROCESSING_BUSY("i017", HttpStatus.SERVICE_UNAVAILABLE, "이미지 처리 요청이 많습니다. 잠시 후 다시 시도하세요."),
    IMAGE_NOT_FOUND("i018", HttpStatus.NOT_FOUND, "이미지를 찾을 수 없습니다."),
    IMAGE_IN_USE("i019", HttpStatus.CONFLICT, "게시글에서 사용 중인 이미지는 삭제할 수 없습니다. 글에서 먼저 지우세요."),
    IMAGE_DELETE_FAILED("i020", HttpStatus.INTERNAL_SERVER_ERROR, "이미지를 삭제하지 못했습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
