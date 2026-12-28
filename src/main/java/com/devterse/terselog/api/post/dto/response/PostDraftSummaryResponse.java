package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDateTime;

/** 임시저장 목록 항목. 본문 대신 미리보기만 담는다. boardId·boardName은 고르지 않았거나 그 게시판이 지워졌으면 null이다 */
@Getter
public class PostDraftSummaryResponse {

    private final Long id;
    private final String title;
    private final String preview;
    private final Long boardId;
    private final String boardName;
    private final Instant updateAt;

    @QueryProjection
    public PostDraftSummaryResponse(Long id, String title, String preview, Long boardId, String boardName, LocalDateTime updateAt) {
        this.id = id;
        this.title = title;
        this.preview = preview;
        this.boardId = boardId;
        this.boardName = boardName;
        this.updateAt = UtcTime.toInstant(updateAt);
    }
}
