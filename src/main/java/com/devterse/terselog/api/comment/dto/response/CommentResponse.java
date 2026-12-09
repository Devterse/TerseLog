package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.post.dto.response.AuthorResponse;
import lombok.Getter;


@Getter
public class CommentResponse {

    private final Long id;
    private final Long postId;
    private final Long parentId;
    private final String content;
    private final AuthorResponse user;

    public CommentResponse(Comment comment) {
        this.id = comment.getId();
        this.postId = comment.getPost().getId();
        this.parentId = (comment.getParent() != null) ? comment.getParent().getId() : null; // null 체크
        this.content = comment.getContent();
        this.user = AuthorResponse.of(comment.getUser());
    }

    public static CommentResponse of(Comment comment) {
        return new CommentResponse(comment);
    }
}
