package com.devterse.terselog.api.chat.service;

import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import com.devterse.terselog.api.chat.dto.response.ChatRoomResponse;
import com.devterse.terselog.api.chat.entity.ChatMember;
import com.devterse.terselog.api.chat.entity.ChatMessage;
import com.devterse.terselog.api.chat.entity.ChatRoom;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.chat.repository.ChatMessageRepository;
import com.devterse.terselog.api.chat.repository.ChatRoomRepository;
import com.devterse.terselog.api.common.generator.IdGenerator;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.devterse.terselog.api.chat.constants.MessageType.TALK;

@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatMemberRepository chatMemberRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final IdGenerator idGenerator;

    @Override
    @Transactional
    public Long createRoom(ChatRoomCreate request, Long creatorId) {
        User creator = userRepository.findById(creatorId).orElseThrow(UserException::notFound);
        ChatRoom chatRoom = chatRoomRepository.save(ChatRoom.builder()
                .name(request.getName())
                .build());

        // 방을 만든 사용자를 멤버로 등록
        chatMemberRepository.save(ChatMember.builder()
                .chatRoom(chatRoom)
                .user(creator)
                .build());
        return chatRoom.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChatRoomResponse> getChatRooms(Long userId) {
        //TODO ChatMemberRepository.findActiveChatRoomsByUserId 구현 후 연결
        return List.of();
    }

    @Override
    @Transactional
    public void sendMessage(ChatMessageRequest request, Long senderId) {
        User sender = userRepository.findById(senderId).orElseThrow(UserException::notFound);
        ChatRoom chatRoom = chatRoomRepository.findById(request.getChatRoomId())
                .orElseThrow(ChatException::roomNotFound);
        if (!chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(chatRoom.getId(), sender.getId())) {
            throw ChatException.accessDenied();
        }

        ChatMessage chatMessage = chatMessageRepository.save(ChatMessage.builder()
                .messageUuid(idGenerator.generateId())
                .chatRoom(chatRoom)
                .sender(sender)
                .content(request.getContent())
                .type(TALK)
                .build());

        // 커밋 후 Redis로 발행된다(ChatRedisPublisher의 AFTER_COMMIT 리스너) -> ChatRedisSubscriber가 WebSocket 구독자에게 전달
        eventPublisher.publishEvent(ChatMessageResponse.from(chatMessage));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isMember(Long chatRoomId, Long userId) {
        return chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(chatRoomId, userId);
    }
}
