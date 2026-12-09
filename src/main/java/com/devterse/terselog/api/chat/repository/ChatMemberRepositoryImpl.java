package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatMember;

import java.util.List;

public class ChatMemberRepositoryImpl implements ChatMemberRepositoryCustom {


    @Override
    public List<ChatMember> findActiveChatRoomsByUserId(Long userId) {
        return List.of();
    }
}
