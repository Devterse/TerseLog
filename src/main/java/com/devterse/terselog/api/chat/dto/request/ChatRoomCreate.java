package com.devterse.terselog.api.chat.dto.request;

import com.devterse.terselog.api.chat.entity.ChatRoom;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatRoomCreate {

    @NotBlank(message = "채팅방 이름을 입력해주세요.")
    @Size(max = ChatRoom.NAME_MAX_LENGTH, message = "채팅방 이름은 {max}자 이하로 입력해주세요.")
    private String name;

    @Builder
    public ChatRoomCreate(String name) {
        this.name = name;
    }
}
