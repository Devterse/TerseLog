package com.devterse.terselog.api.common.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("page는 0부터인 Spring Page와 달리 1부터 시작한다(요청 PagingDto와 동일)")
    void page_isOneBased() {
        // given
        PageImpl<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(0, 2), 5);

        // when
        PageResponse<String> res = PageResponse.of(page);

        // then
        assertThat(res.page()).isEqualTo(1);
        assertThat(res.size()).isEqualTo(2);
        assertThat(res.totalElements()).isEqualTo(5);
        assertThat(res.totalPages()).isEqualTo(3);
        assertThat(res.first()).isTrue();
        assertThat(res.last()).isFalse();
        assertThat(res.content()).containsExactly("a", "b");
    }

    @Test
    @DisplayName("마지막 페이지는 page=totalPages, last=true, first=false다")
    void lastPage() {
        PageResponse<String> res = PageResponse.of(new PageImpl<>(List.of("e"), PageRequest.of(2, 2), 5));

        assertThat(res.page()).isEqualTo(3);
        assertThat(res.first()).isFalse();
        assertThat(res.last()).isTrue();
    }

    @Test
    @DisplayName("빈 결과도 page=1, totalPages=0, first·last=true로 직렬화된다")
    void emptyPage() {
        PageResponse<String> res = PageResponse.of(new PageImpl<>(new ArrayList<>(), PageRequest.of(0, 10), 0));

        assertThat(res.content()).isEmpty();
        assertThat(res.page()).isEqualTo(1);
        assertThat(res.totalPages()).isZero();
        assertThat(res.first()).isTrue();
        assertThat(res.last()).isTrue();
    }

    @Test
    @DisplayName("JSON 키는 content, page, size, totalElements, totalPages, first, last 순서이고 다른 키는 없다")
    void json_keyOrder() throws Exception {
        PageResponse<String> res = PageResponse.of(new PageImpl<>(List.of("a"), PageRequest.of(0, 10), 1));

        JsonNode node = mapper.readTree(mapper.writeValueAsString(res));

        List<String> keys = new ArrayList<>();
        node.propertyNames().forEach(keys::add);
        assertThat(keys).containsExactly("content", "page", "size", "totalElements", "totalPages", "first", "last");
        assertThat(node.get("page").asInt()).isEqualTo(1);
    }
}
