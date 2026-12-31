package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** 기준값 0: 모든 페이지를 두 단계(id 고르기 → 본 조회)로 읽는다. 공통 시나리오를 이 경로로 다시 확인한다. */
@TestPropertySource(properties = "app.post.list-deferred-join-offset=0")
class PostListDeferredDbTest extends PostListPagingDbTest {

    @Test
    @DisplayName("두 단계 경로는 id 고르기 + 본 조회 + count, 쿼리 3개다")
    void deferred_threeStatements() {
        seedTies();
        Statistics stats = stats();
        em.flush();
        em.clear();
        stats.clear();

        postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(0, 3), null);

        assertThat(stats.getPrepareStatementCount()).isEqualTo(3);
    }
}
