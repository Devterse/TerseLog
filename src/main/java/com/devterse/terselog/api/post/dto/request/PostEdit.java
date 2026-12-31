package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.common.text.TextUtil;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.entity.Post;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;

@Getter
public class PostEdit {

    @NotBlank(message = "제목을 입력해주세요.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "제목은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotBlank(message = "내용을 입력해주세요.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")
    private final String content;

    @NotNull(message = "게시판을 선택해주세요.")
    private final Long boardId;

    // 공개 범위. 나중에 추가한 필드라 PUT이지만 선택이다. 생략하면 지금 값을 유지한다(옛 화면이 나만 보기 글을 공개로 바꾸지 않게)
    private final PostVisibility visibility;

    @Builder
    public PostEdit(Long boardId, String content, String title, PostVisibility visibility) {
        this.boardId = boardId;
        this.content = content;
        // 앞뒤 공백만 있는 제목을 막고 목록에서 제목이 공백으로 밀리지 않게 검증 전에 앞뒤 공백을 지운다.
        // 본문은 들여쓰기·줄바꿈이 의미가 있을 수 있어 그대로 둔다
        this.title = TextUtil.strip(title);
        this.visibility = visibility;
    }
}
