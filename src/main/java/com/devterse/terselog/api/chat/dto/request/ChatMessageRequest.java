package com.devterse.terselog.api.chat.dto.request;

import com.devterse.terselog.api.chat.entity.ChatMessage;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChatMessageRequest {

    @NotNull(message = "채팅방을 선택해 주세요.")
    private Long chatRoomId;

    @NotBlank(message = "메시지를 입력해 주세요.")
    @Size(max = ChatMessage.CONTENT_MAX_LENGTH, message = "메시지는 {max}자 이하로 입력해 주세요.")
    private String content;

}
