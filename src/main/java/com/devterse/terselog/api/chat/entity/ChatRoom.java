package com.devterse.terselog.api.chat.entity;

import com.devterse.terselog.api.chat.constants.ChatRoomType;
import com.devterse.terselog.api.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_chat_room")
public class ChatRoom extends BaseEntity {

    public static final int NAME_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChatRoomType type;

    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @Builder
    public ChatRoom(String name, ChatRoomType type) {
        this.name = name;
        this.type = type != null ? type : ChatRoomType.GROUP;
    }
}
