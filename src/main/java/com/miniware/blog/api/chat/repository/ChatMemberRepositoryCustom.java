package com.miniware.blog.api.chat.repository;

import com.miniware.blog.api.chat.entity.ChatMember;

import java.util.List;

public interface ChatMemberRepositoryCustom {

    List<ChatMember> findActiveChatRoomsByUserId(Long userId);

}
