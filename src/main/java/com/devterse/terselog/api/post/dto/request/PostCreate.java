package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.text.TextUtil;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class PostCreate {

    @NotBlank(message = "제목을 입력해주세요.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "제목은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotBlank(message = "내용을 입력해주세요.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")
    private final String content;

    // 이어 쓰던 임시저장(선택). 글을 등록하면서 함께 지운다. 본인 것이 아니거나 이미 없으면 무시한다
    private final Long draftId;

    // 공개 범위(선택). 생략하면 모두에게 공개
    private final PostVisibility visibility;

    @Builder
    public PostCreate(String title, String content, Long draftId, PostVisibility visibility) {
        // 앞뒤 공백만 있는 제목을 막고 목록에서 제목이 공백으로 밀리지 않게 검증 전에 앞뒤 공백을 지운다.
        // 본문은 들여쓰기·줄바꿈이 의미가 있을 수 있어 그대로 둔다
        this.title = TextUtil.strip(title);
        this.content = content;
        this.draftId = draftId;
        this.visibility = visibility;
    }

    public Post toEntity(User user, Board board) {
        return Post.builder()
                .title(title)
                .content(content)
                .user(user)
                .board(board)
                .visibility(visibility)
                .build();
    }

}
