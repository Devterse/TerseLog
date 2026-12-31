package com.devterse.terselog.api.common.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PagingDtoTest {

    @Test
    @DisplayName("size가 100을 넘으면 100으로 제한한다")
    void size_capped() {
        assertThat(new PagingDto(1, 101).getSize()).isEqualTo(100);
        assertThat(new PagingDto(1, 2000).getSize()).isEqualTo(100);
        assertThat(new PagingDto(1, 100).getSize()).isEqualTo(100);
        assertThat(new PagingDto(1, 50).getSize()).isEqualTo(50);
    }

    @Test
    @DisplayName("size가 null·0·음수면 기본값 10이다")
    void size_default() {
        assertThat(new PagingDto(1, null).getSize()).isEqualTo(10);
        assertThat(new PagingDto(1, 0).getSize()).isEqualTo(10);
        assertThat(new PagingDto(1, -5).getSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("page가 null·0·음수면 기본값 1이고 toPageable은 0-based다")
    void page_default() {
        assertThat(new PagingDto(null, 10).getPage()).isEqualTo(1);
        assertThat(new PagingDto(0, 10).getPage()).isEqualTo(1);
        assertThat(new PagingDto(-1, 10).getPage()).isEqualTo(1);
        assertThat(new PagingDto(3, 20).toPageable().getPageNumber()).isEqualTo(2);
        assertThat(new PagingDto(3, 2000).toPageable().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("page가 아주 커도 건너뛸 행 수는 int 범위를 넘지 않는다")
    void page_offsetFitsInt() {
        assertThat(new PagingDto(Integer.MAX_VALUE, 100).toPageable().getOffset()).isLessThanOrEqualTo(Integer.MAX_VALUE);
        assertThat(new PagingDto(Integer.MAX_VALUE, 1).toPageable().getOffset()).isLessThanOrEqualTo(Integer.MAX_VALUE);
    }
}
