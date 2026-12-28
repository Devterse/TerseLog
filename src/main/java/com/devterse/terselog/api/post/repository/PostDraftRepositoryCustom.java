package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.response.PostDraftSummaryResponse;

import java.util.List;

public interface PostDraftRepositoryCustom {

    List<PostDraftSummaryResponse> findSummaries(Long userId);

    // 이 회원의 임시저장이 아니거나 이미 지워졌으면 0
    long deleteMine(Long id, Long userId);

    long deleteAllByUserId(Long userId);
}
