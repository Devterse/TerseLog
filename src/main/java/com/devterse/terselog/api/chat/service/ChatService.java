package com.devterse.terselog.api.chat.service;

import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;
import com.devterse.terselog.api.chat.dto.response.ChatRoomResponse;

import java.util.List;

public interface ChatService {

    Long createRoom(ChatRoomCreate request, Long creatorId);
    List<ChatRoomResponse> getChatRooms(Long userId);
    void sendMessage(ChatMessageRequest message, Long senderId);
    boolean isMember(Long chatRoomId, Long userId);

}
