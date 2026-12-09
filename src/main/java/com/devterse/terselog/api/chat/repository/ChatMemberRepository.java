package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatMember;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMemberRepository extends JpaRepository<ChatMember, Long>, ChatMemberRepositoryCustom {

    boolean existsByUserId(Long userId);

    boolean existsByChatRoomIdAndUserIdAndIsActiveTrue(Long chatRoomId, Long userId);

}
