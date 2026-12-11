package com.devterse.terselog.api.post.dto.response;

import lombok.Getter;

/** 좋아요·좋아요 취소 결과. 버튼 상태와 숫자를 바로 갱신할 수 있게 둘 다 내려준다. */
@Getter
public class PostLikeResponse {

    private final boolean liked;
    private final int likeCnt;

    public PostLikeResponse(boolean liked, int likeCnt) {
        this.liked = liked;
        this.likeCnt = likeCnt;
    }

    public static PostLikeResponse of(boolean liked, int likeCnt) {
        return new PostLikeResponse(liked, likeCnt);
    }
}
