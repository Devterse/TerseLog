package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** 기준값 3: OFFSET 2는 한 쿼리, OFFSET 3은 두 단계다. 두 경로의 순서·전체 건수는 부모 클래스 시나리오가 확인한다. */
@TestPropertySource(properties = "app.post.list-deferred-join-offset=3")
class PostListDeferredBoundaryDbTest extends PostListPagingDbTest {

    private int statements(int page) {
        seedTies();
        Statistics stats = stats();
        em.flush();
        em.clear();
        stats.clear();
        // size 1이라 OFFSET = page. 7건이라 count도 나간다
        postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(page, 1), null);
        return (int) stats.getPrepareStatementCount();
    }

    @Test
    @DisplayName("OFFSET이 기준값-1이면 한 쿼리 경로(쿼리 2개)다")
    void belowThreshold_oneQuery() {
        assertThat(statements(2)).isEqualTo(2);
    }

    @Test
    @DisplayName("OFFSET이 기준값이면 두 단계 경로(쿼리 3개)다")
    void atThreshold_deferred() {
        assertThat(statements(3)).isEqualTo(3);
    }
}
