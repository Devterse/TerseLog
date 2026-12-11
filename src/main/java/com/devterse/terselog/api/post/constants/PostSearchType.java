package com.devterse.terselog.api.post.constants;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.StringPath;
import lombok.RequiredArgsConstructor;

import static com.devterse.terselog.api.post.entity.QPost.post;

@RequiredArgsConstructor
public enum PostSearchType {

    TITLE(post.title),      // 제목
    CONTENT(post.content);  // 내용

    private final StringPath path;

    public BooleanExpression contains(String keyword) {
        return path.containsIgnoreCase(keyword);
    }
}
