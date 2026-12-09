package com.devterse.terselog.api.chat.repository;

import com.devterse.terselog.api.chat.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    boolean existsBySenderId(Long senderId);

}
