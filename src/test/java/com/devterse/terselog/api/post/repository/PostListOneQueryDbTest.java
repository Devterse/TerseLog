package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import static org.assertj.core.api.Assertions.assertThat;

/** 기본 기준값(1000)에서 앞쪽 페이지는 한 쿼리 경로다. 공통 시나리오는 부모 클래스가 확인한다. */
class PostListOneQueryDbTest extends PostListPagingDbTest {

    @Test
    @DisplayName("기준값 미만 OFFSET은 목록 한 쿼리 + count, 쿼리 2개다")
    void oneQuery_twoStatements() {
        seedTies();
        Statistics stats = stats();
        em.flush();
        em.clear();
        stats.clear();

        postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(0, 3), null);

        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
    }
}
