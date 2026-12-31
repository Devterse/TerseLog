package com.devterse.terselog.api.post.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 같은 게시판의 이전 글(바로 전에 쓴 글)과 다음 글(바로 뒤에 쓴 글). 없으면 null이다 */
@Getter
@AllArgsConstructor
public class AdjacentPostsResponse {

    private final PostLinkResponse previous;
    private final PostLinkResponse next;
}
