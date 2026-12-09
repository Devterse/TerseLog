package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatRoom;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {
}
