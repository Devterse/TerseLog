package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatMember;

import java.util.List;

public interface ChatMemberRepositoryCustom {

    List<ChatMember> findActiveChatRoomsByUserId(Long userId);

}
