package com.miniware.blog.api.chat.service;

import com.miniware.blog.api.auth.model.CustomUserDetails;
import com.miniware.blog.api.chat.dto.request.ChatMessageRequest;
import com.miniware.blog.api.chat.dto.response.ChatRoomResponse;

import java.security.Principal;
import java.util.List;

public interface ChatService {

    Long createRoom(String name);
    List<ChatRoomResponse> getChatRooms(Long userId);
    void sendMessage(ChatMessageRequest message, CustomUserDetails userDetails);

}
