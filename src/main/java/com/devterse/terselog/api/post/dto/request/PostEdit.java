package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.post.entity.Post;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;

@Getter
public class PostEdit {

    @NotBlank(message = "타이틀을 입력해주세요.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "타이틀은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotBlank(message = "컨텐츠를 입력해주세요.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "컨텐츠는 {max}자 이하로 입력해주세요.")
    private final String content;

    @NotNull(message = "게시판 타입을 선택해 주세요.")
    private final Long boardId;

    @Builder
    public PostEdit(Long boardId, String content, String title) {
        this.boardId = boardId;
        this.content = content;
        this.title = title;
    }
}
