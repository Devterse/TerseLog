package com.devterse.terselog.api.post.dto.response;

import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

/** 다른 글로 가는 링크에 필요한 값(번호와 제목) */
@Getter
public class PostLinkResponse {

    private final Long id;
    private final String title;

    @QueryProjection
    public PostLinkResponse(Long id, String title) {
        this.id = id;
        this.title = title;
    }
}
