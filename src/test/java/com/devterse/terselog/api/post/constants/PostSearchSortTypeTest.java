package com.devterse.terselog.api.post.constants;

import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.devterse.terselog.api.post.entity.QPost.post;
import static org.assertj.core.api.Assertions.assertThat;

class PostSearchSortTypeTest {

    private void assertDesc(PostSortType type, com.querydsl.core.types.Expression<?> expected) {
        OrderSpecifier<?> order = type.toOrder();
        assertThat(order.getOrder()).isEqualTo(Order.DESC);
        assertThat(order.getTarget()).isEqualTo(expected);
    }

    @Test
    @DisplayName("PostSortType 각 상수는 기대 경로의 DESC 정렬을 반환한다")
    void sortType_toOrder() {
        assertDesc(PostSortType.RECENT, post.createAt);
        assertDesc(PostSortType.GREAT, post.likeCnt);
        assertDesc(PostSortType.COMMENT, post.commentCnt);
        assertDesc(PostSortType.HITS, post.viewCnt);
    }

    @Test
    @DisplayName("PostSearchType.contains는 null이 아닌 조건을 반환하며 경로가 맞다")
    void searchType_contains() {
        assertThat(PostSearchType.TITLE.contains("abc")).isNotNull();
        assertThat(PostSearchType.CONTENT.contains("abc")).isNotNull();
        assertThat(PostSearchType.TITLE.contains("abc").toString()).contains("post.title");
        assertThat(PostSearchType.CONTENT.contains("abc").toString()).contains("post.content");
    }
}
