package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;
import org.springframework.util.StringUtils;

@Getter
public class PostCreate {

    @NotBlank(message = "제목을 입력해주세요.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "제목은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotBlank(message = "내용을 입력해주세요.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")
    private final String content;

    @Builder
    public PostCreate(String title, String content) {
        // 앞뒤 공백만 있는 제목을 막고 목록에서 제목이 공백으로 밀리지 않게 검증 전에 앞뒤 공백을 지운다.
        // 본문은 들여쓰기·줄바꿈이 의미가 있을 수 있어 그대로 둔다
        this.title = StringUtils.trimWhitespace(title);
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
