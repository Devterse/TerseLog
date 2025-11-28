package com.miniware.blog.api.chat.repository;

import com.miniware.blog.api.chat.entity.ChatMember;

import java.util.List;

public class ChatMemberRepositoryImpl implements ChatMemberRepositoryCustom {


    @Override
    public List<ChatMember> findActiveChatRoomsByUserId(Long userId) {
        return List.of();
    }
}
