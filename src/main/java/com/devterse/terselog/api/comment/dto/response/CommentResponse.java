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
    private final LocalDateTime createAt;
    private final LocalDateTime updateAt;

    public CommentResponse(Comment comment) {
        this.id = comment.getId();
        this.postId = comment.getPost().getId();
        this.parentId = (comment.getParent() != null) ? comment.getParent().getId() : null; // null 체크
        this.deleted = comment.isDeleted();
        this.content = deleted ? Comment.DELETED_CONTENT : comment.getContent();
        this.user = deleted ? null : AuthorResponse.of(comment.getUser());
        this.createAt = comment.getCreateAt();
        this.updateAt = comment.getUpdateAt();
    }

    public static CommentResponse of(Comment comment) {
        return new CommentResponse(comment);
    }
}
