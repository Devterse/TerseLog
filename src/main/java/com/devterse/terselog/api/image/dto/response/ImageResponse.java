package com.devterse.terselog.api.image.dto.response;

import lombok.Getter;

/**
 * 업로드한 이미지 주소. 서버에 {@code app.image.public-base-url}이 설정돼 있으면(운영) 절대 주소(예: {@code https://api.example.com/images/x.jpg})이고
 * 그대로 본문에 넣어 쓴다. 비어 있으면 서버 기준 경로({@code /images/...})이므로 클라이언트가 API 주소를 앞에 붙여 쓴다.
 */
@Getter
public class ImageResponse {

    private final String url;

    private ImageResponse(String url) {
        this.url = url;
    }

    public static ImageResponse of(String url) {
        return new ImageResponse(url);
    }
}
