package com.devterse.terselog.api.post.constants;

import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import lombok.RequiredArgsConstructor;

import static com.devterse.terselog.api.post.entity.QPost.post;

@RequiredArgsConstructor
public enum PostSortType {

    RECENT(post.createAt),      // 최근순
    GREAT(post.likeCnt),        // 좋아요순
    COMMENT(post.commentCnt),   // 댓글순
    HITS(post.viewCnt);         // 조회순

    private final ComparableExpressionBase<?> path;

    public OrderSpecifier<?> toOrder() {
        return path.desc();
    }
}
