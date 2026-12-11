package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.post.constants.PostSearchType;
import com.devterse.terselog.api.post.constants.PostSortType;
import lombok.Builder;
import lombok.Getter;

import java.util.Optional;

@Getter
public class PostSearch  {

    private final PostSearchType searchType;
    private final String keyValue;
    private final PostSortType sortType;

    @Builder
    public PostSearch(PostSearchType searchType, String keyValue, PostSortType sortType) {
        this.searchType = searchType;
        this.keyValue = keyValue;
        this.sortType = Optional.ofNullable(sortType).orElse(PostSortType.RECENT);
    }
}
