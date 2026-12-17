package com.devterse.terselog.api.comment.dto.request;

import com.devterse.terselog.api.comment.entity.Comment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class CommentCreate {

    @Size(max = Comment.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")   // 최소 길이는 @NotBlank(공백만 있는 댓글 거부)
    @NotBlank(message = "내용을 입력해주세요.")
    private final String content;

    private final Long parentId;

    @Builder
    public CommentCreate(String content, Long parentId) {
        this.content = content;
        this.parentId = parentId;
    }
}
