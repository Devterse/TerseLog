package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.user.dto.response.AuthorResponse;
import lombok.Getter;

import java.time.Instant;


@Getter
public class CommentResponse {

    private final Long id;
    private final Long postId;
    private final Long parentId;
    private final String content;
    private final AuthorResponse user;  // 삭제된 댓글이면 null
    private final boolean deleted;
    private final long replyCount;      // 대댓글 수. 대댓글 목록에서는 항상 0
    private final Instant createAt;
    private final Instant updateAt;

    public CommentResponse(Comment comment, long replyCount) {
        this.id = comment.getId();
        this.postId = comment.getPost().getId();
        this.parentId = (comment.getParent() != null) ? comment.getParent().getId() : null; // null 체크
        this.deleted = comment.isDeleted();
        this.content = deleted ? Comment.DELETED_CONTENT : comment.getContent();
        this.user = deleted ? null : AuthorResponse.of(comment.getUser());
        this.replyCount = replyCount;
        this.createAt = UtcTime.toInstant(comment.getCreateAt());
        this.updateAt = UtcTime.toInstant(comment.getUpdateAt());
    }

    public static CommentResponse of(Comment comment) {
        return new CommentResponse(comment, 0);
    }

    public static CommentResponse of(Comment comment, long replyCount) {
        return new CommentResponse(comment, replyCount);
    }
}
