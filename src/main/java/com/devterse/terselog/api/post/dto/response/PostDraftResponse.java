package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.entity.PostDraft;
import lombok.Getter;

import java.time.Instant;

/** 임시저장한 글 하나. boardId는 고르지 않았거나 그 게시판이 지워졌으면 null이다 */
@Getter
public class PostDraftResponse {

    private final Long id;
    private final String title;
    private final String content;
    private final Long boardId;
    private final PostVisibility visibility;
    private final Instant updateAt;

    public PostDraftResponse(PostDraft draft) {
        this.id = draft.getId();
        this.title = draft.getTitle();
        this.content = draft.getContent();
        this.boardId = draft.getBoard() == null ? null : draft.getBoard().getId();
        this.visibility = draft.getVisibility();
        this.updateAt = UtcTime.toInstant(draft.getUpdateAt());
    }
}
