package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.comment.entity.Comment;
import lombok.Getter;

import java.time.LocalDateTime;

/** 내 댓글 목록용 응답. 어느 글에 단 댓글인지 보여줄 수 있게 게시글 제목을 함께 준다. */
@Getter
public class MyCommentResponse {

    private final Long id;
    private final Long postId;
    private final String postTitle;
    private final Long parentId;
    private final String content;
    private final LocalDateTime createAt;
    private final LocalDateTime updateAt;

    public MyCommentResponse(Comment comment) {
        this.id = comment.getId();
        this.postId = comment.getPost().getId();
        this.postTitle = comment.getPost().getTitle();
        this.parentId = (comment.getParent() != null) ? comment.getParent().getId() : null;
        this.content = comment.getContent();
        this.createAt = comment.getCreateAt();
        this.updateAt = comment.getUpdateAt();
    }

    public static MyCommentResponse of(Comment comment) {
        return new MyCommentResponse(comment);
    }
}
