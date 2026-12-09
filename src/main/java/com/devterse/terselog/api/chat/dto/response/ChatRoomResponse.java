package com.devterse.terselog.api.chat.dto.response;

import com.devterse.terselog.api.chat.constants.ChatRoomType;
import com.devterse.terselog.api.chat.entity.ChatMember;
import lombok.Getter;

@Getter
public class ChatRoomResponse {

    private final Long roomId;
    private final String roomName;
    private final boolean isActive;
    private final ChatRoomType type;

    private ChatRoomResponse(ChatMember chatMember) {
        this.roomId = chatMember.getChatRoom().getId();
        this.roomName = chatMember.getChatRoom().getName();
        this.isActive = chatMember.getIsActive();
        this.type = chatMember.getChatRoom().getType();
    }

    public static ChatRoomResponse from(ChatMember chatMember) {
        return new ChatRoomResponse(chatMember);
    }
}
