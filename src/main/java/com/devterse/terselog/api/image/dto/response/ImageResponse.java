package com.devterse.terselog.api.image.dto.response;

import lombok.Getter;

/** 업로드한 이미지 주소. 서버 기준 경로(/images/...)이므로 클라이언트는 API 주소를 앞에 붙여 쓴다. */
@Getter
public class ImageResponse {

    private final String url;

    public ImageResponse(String url) {
        this.url = url;
    }

    public static ImageResponse of(String url) {
        return new ImageResponse(url);
    }
}
