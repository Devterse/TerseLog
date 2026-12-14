package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

public interface PostRepositoryCustom {

    Optional<PostResponse> findDetailById(Long id);

    Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable);

    Page<PostSummaryResponse> findByUserId(Long userId, Pageable pageable);
}
