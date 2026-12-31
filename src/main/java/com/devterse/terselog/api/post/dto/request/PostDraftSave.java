package com.devterse.terselog.api.post.dto.request;

import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.entity.Post;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 임시저장 등록·수정 요청. 쓰는 중이라 제목·본문이 비어 있어도 되지만 필드는 보내야 한다. boardId는 고르지 않았으면 null이다 */
@Getter
public class PostDraftSave {

    @NotNull(message = "제목이 필요합니다.")
    @Size(max = Post.TITLE_MAX_LENGTH, message = "제목은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotNull(message = "내용이 필요합니다.")
    @Size(max = Post.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")
    private final String content;

    private final Long boardId;

    // 게시할 때 쓸 공개 범위(선택). 생략하면 등록은 모두에게 공개, 수정은 지금 값을 유지한다
    private final PostVisibility visibility;

    @Builder
    public PostDraftSave(Long boardId, String title, String content, PostVisibility visibility) {
        this.boardId = boardId;
        this.title = title;
        this.content = content;
        this.visibility = visibility;
    }
}
