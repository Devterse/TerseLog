package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDateTime;

/** 내 댓글 목록용 응답. 어느 글에 단 댓글인지 보여줄 수 있게 게시글 제목을 함께 준다. */
@Getter
public class MyCommentResponse {

    private final Long id;
    private final Long postId;
    private final String postTitle;
    private final Long parentId;
    private final String content;
    private final Instant createAt;
    private final Instant updateAt;

    /** 내 댓글 쿼리(CommentRepositoryImpl.findByUserId) 프로젝션용. 게시글은 본문 없이 id·제목만 읽는다 */
    @QueryProjection
    public MyCommentResponse(Long id, Long postId, String postTitle, Long parentId, String content,
                             LocalDateTime createAt, LocalDateTime updateAt) {
        this.id = id;
        this.postId = postId;
        this.postTitle = postTitle;
        this.parentId = parentId;
        this.content = content;
        this.createAt = UtcTime.toInstant(createAt);
        this.updateAt = UtcTime.toInstant(updateAt);
    }
}
