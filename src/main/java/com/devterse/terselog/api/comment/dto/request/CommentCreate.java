package com.devterse.terselog.api.comment.dto.request;

import com.devterse.terselog.api.comment.entity.Comment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class CommentCreate {

    @Size(min = Comment.CONTENT_MIN_LENGTH, max = Comment.CONTENT_MAX_LENGTH, message = "내용은 {min}~{max}자까지 입력해주세요.")
    @NotBlank(message = "내용을 입력해주세요.")
    private final String content;

    private final Long parentId;

    @Builder
    public CommentCreate(String content, Long parentId) {
        this.content = content;
        this.parentId = parentId;
    }
}
