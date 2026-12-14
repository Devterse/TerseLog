package com.devterse.terselog.api.chat.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.chat.constants.MessageStatus;
import com.devterse.terselog.api.chat.constants.MessageType;
import com.devterse.terselog.api.chat.entity.ChatMessage;
import lombok.*;
import lombok.extern.jackson.Jacksonized;

import java.time.Instant;

import static com.devterse.terselog.api.chat.constants.MessageStatus.*;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
@Jacksonized
public class ChatMessageResponse {

    private final String messageUuid;    // 메시지 ID(NanoID)
    private final Long messageId;        // DB ID
    private final Long chatRoomId;       // 채팅방 ID
    private final String content;        // 메시지 내용
    private final Long senderId;         // 보낸 사람 ID
    private final String senderName;     // 보낸 사람 이름
    private final MessageType type;      // 메시지 타입
    private final MessageStatus status;  // 메시지 상태
    private final Instant createdAt;  //메세지 생성 시간

    public static ChatMessageResponse from(ChatMessage message) {
        return ChatMessageResponse.builder()
                .messageUuid(message.getMessageUuid())
                .messageId(message.getId())
                .chatRoomId(message.getChatRoom().getId())
                .content(message.getContent())
                .senderId(message.getSender().getId())
                .senderName(message.getSender().getDisplayName())
                .type(message.getType())
                .status(message.getId()!= null ? DELIVERED : SENDING)
                .createdAt(UtcTime.toInstant(message.getCreateAt()))
                .build();
    }

}
