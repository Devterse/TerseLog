package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface ChatMemberRepository extends JpaRepository<ChatMember, Long>, ChatMemberRepositoryCustom {

    // 회원 탈퇴 시 참여 중인 채팅방에서 모두 나간다. 같은 트랜잭션의 회원 변경을 먼저 반영(flush)한다
    @Modifying(flushAutomatically = true)
    @Query("update ChatMember m set m.isActive = false, m.leftAt = :leftAt where m.user.id = :userId and m.isActive = true")
    int deactivateAllByUserId(@Param("userId") Long userId, @Param("leftAt") LocalDateTime leftAt);

    boolean existsByChatRoomIdAndUserIdAndIsActiveTrue(Long chatRoomId, Long userId);

}
