package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.common.text.TextUtil;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/**
 * 모든 게시판의 글 목록 조건. 정렬은 받지 않고 늘 최근순이다
 * (댓글순·조회순은 게시판 안에서만 인덱스로 읽을 수 있어, 전체에서는 요청마다 모든 글을 정렬하게 된다).
 */
@Getter
public class PostSearchAll {

    @Size(max = PostSearch.KEYWORD_MAX_LENGTH, message = "검색어는 {max}자 이하로 입력해주세요.")
    private final String keyValue;

    @Builder
    public PostSearchAll(String keyValue) {
        this.keyValue = TextUtil.strip(keyValue);
    }

    public PostSearch toPostSearch() {
        return PostSearch.builder().keyValue(keyValue).build();
    }
}
