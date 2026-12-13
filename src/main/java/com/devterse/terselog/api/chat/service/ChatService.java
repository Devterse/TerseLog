package com.devterse.terselog.api.chat.service;

import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;

public interface ChatService {

    Long createRoom(ChatRoomCreate request, Long creatorId);
    void sendMessage(ChatMessageRequest message, Long senderId);
    boolean isMember(Long chatRoomId, Long userId);

}
