package com.miniware.blog.api.chat.entity;

import com.miniware.blog.api.common.entity.BaseEntity;
import com.miniware.blog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_chat_member")
public class ChatMember extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id")
    private ChatRoom chatRoom;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(nullable = false)
    private Boolean isActive;

    private LocalDateTime joinedAt;

    private LocalDateTime leftAt;

    @Builder
    public ChatMember(ChatRoom chatRoom, User user, Boolean isActive) {
        this.chatRoom = chatRoom;
        this.user = user;
        this.isActive = true;
    }
}
