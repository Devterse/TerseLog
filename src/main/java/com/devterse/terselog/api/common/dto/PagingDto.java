package com.devterse.terselog.api.common.dto;

import lombok.Builder;
import lombok.Getter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;


@Getter
public class PagingDto {

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 100;

    private final int page;
    private final int size;

    @Builder
    public PagingDto(Integer page, Integer size) {
        this.size = (size == null || size < 1) ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        // JPA는 건너뛸 행 수를 int로 받는다. 넘으면 500이 되므로 int에 들어가는 마지막 페이지로 줄인다
        this.page = (page == null || page < 1) ? DEFAULT_PAGE : Math.min(page, Integer.MAX_VALUE / this.size);
    }

    public Pageable toPageable() {
        return PageRequest.of(page - 1, size);
    }
}
