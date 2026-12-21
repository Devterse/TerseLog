package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.post.constants.PostSearchType;
import com.devterse.terselog.api.post.constants.PostSortType;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;
import org.springframework.util.StringUtils;

import java.util.Optional;

@Getter
public class PostSearch  {

    // 검색은 인덱스를 못 쓰는 LIKE '%kw%'(본문 TEXT 포함)라 긴 검색어로 비용을 키우지 못하게 길이를 제한한다
    public static final int KEYWORD_MAX_LENGTH = 100;

    private final PostSearchType searchType;
    @Size(max = KEYWORD_MAX_LENGTH, message = "검색어는 {max}자 이하로 입력해주세요.")
    private final String keyValue;
    private final PostSortType sortType;

    @Builder
    public PostSearch(PostSearchType searchType, String keyValue, PostSortType sortType) {
        this.searchType = searchType;
        // 앞뒤 공백은 검색어가 아니다. 공백만이면 ""가 되어 검색 조건 없이 조회한다(@Size는 지운 뒤 값에 적용)
        this.keyValue = StringUtils.trimWhitespace(keyValue);
        this.sortType = Optional.ofNullable(sortType).orElse(PostSortType.RECENT);
    }
}
