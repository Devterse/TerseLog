package com.devterse.terselog.api.post.dto;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostSearchTrimTest {

    @Test
    @DisplayName("검색어 앞뒤 공백은 지워지고 가운데 공백은 유지된다")
    void trimsEdges() {
        assertThat(PostSearch.builder().keyValue("  a b \t").build().getKeyValue()).isEqualTo("a b");
    }

    @Test
    @DisplayName("공백만 있는 검색어는 빈 문자열이 된다")
    void blankBecomesEmpty() {
        assertThat(PostSearch.builder().keyValue("   ").build().getKeyValue()).isEmpty();
    }

    @Test
    @DisplayName("검색어가 null이면 null로 남는다")
    void nullStaysNull() {
        assertThat(PostSearch.builder().keyValue(null).build().getKeyValue()).isNull();
    }
}
