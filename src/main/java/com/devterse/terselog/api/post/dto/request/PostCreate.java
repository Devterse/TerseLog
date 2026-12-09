package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class PostCreate {

    @NotBlank(message = "타이틀을 입력해주세요.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "타이틀은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotBlank(message = "컨텐츠를 입력해주세요.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "컨텐츠는 {max}자 이하로 입력해주세요.")
    private final String content;

    @Builder
    public PostCreate(String title, String content) {
        this.title = title;
        this.content = content;
    }

    public Post toEntity(User user, Board board) {
        return Post.builder()
                .title(title)
                .content(content)
                .user(user)
                .board(board)
                .build();
    }

}
