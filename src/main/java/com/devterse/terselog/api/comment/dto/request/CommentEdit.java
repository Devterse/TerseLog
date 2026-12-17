package com.devterse.terselog.api.comment.dto.request;

import com.devterse.terselog.api.comment.entity.Comment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

// 필드가 하나인 요청 DTO는 ChatRoomCreate와 같은 형태로 둔다(단일 인자 생성자는 Jackson이 위임 생성자로 해석할 수 있어 기본 생성자로 역직렬화).
// 기본 생성자는 Jackson 전용이라 외부에서 빈 객체를 만들지 못하게 PROTECTED로 둔다(Jackson 3는 protected 생성자도 사용)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CommentEdit {

    @Size(max = Comment.CONTENT_MAX_LENGTH, message = "내용은 {max}자 이하로 입력해주세요.")   // 최소 길이는 @NotBlank(공백만 있는 댓글 거부)
    @NotBlank(message = "내용을 입력해주세요.")
    private String content;

    @Builder
    public CommentEdit(String content) {
        this.content = content;
    }
}
