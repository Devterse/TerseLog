package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.post.dto.response.AuthorResponse;
import lombok.Getter;

import java.time.LocalDateTime;


@Getter
public class CommentResponse {

    private final Long id;
    private final Long postId;
    private final Long parentId;
    private final String content;
    private final AuthorResponse user;  // 삭제된 댓글이면 null
    private final boolean deleted;
    private final long replyCount;      // 대댓글 수. 대댓글 목록에서는 항상 0
    private final LocalDateTime createAt;
    private final LocalDateTime updateAt;

    public CommentResponse(Comment comment, long replyCount) {
        this.id = comment.getId();
        this.postId = comment.getPost().getId();
        this.parentId = (comment.getParent() != null) ? comment.getParent().getId() : null; // null 체크
        this.deleted = comment.isDeleted();
        this.content = deleted ? Comment.DELETED_CONTENT : comment.getContent();
        this.user = deleted ? null : AuthorResponse.of(comment.getUser());
        this.replyCount = replyCount;
        this.createAt = comment.getCreateAt();
        this.updateAt = comment.getUpdateAt();
    }

    public static CommentResponse of(Comment comment) {
        return new CommentResponse(comment, 0);
    }

    public static CommentResponse of(Comment comment, long replyCount) {
        return new CommentResponse(comment, replyCount);
    }
}
