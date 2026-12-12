package com.devterse.terselog.api.common.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 페이지 응답 계약. Spring Data의 PageImpl을 그대로 직렬화하면 구조가 보장되지 않으므로(Boot 4 경고) 이 형태로 고정한다.
 * page는 요청(PagingDto.page)과 같이 1부터 시작한다.
 */
@JsonPropertyOrder({"content", "page", "size", "totalElements", "totalPages", "first", "last"})
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber() + 1, page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.isFirst(), page.isLast());
    }
}
