package com.devterse.terselog.api.chat.service;

import com.devterse.terselog.api.chat.constants.ChatCode;
import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;
import com.devterse.terselog.api.chat.entity.ChatMember;
import com.devterse.terselog.api.chat.entity.ChatMessage;
import com.devterse.terselog.api.chat.entity.ChatRoom;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.chat.repository.ChatMessageRepository;
import com.devterse.terselog.api.chat.repository.ChatRoomRepository;
import com.devterse.terselog.api.common.generator.IdGenerator;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceImplTest {

    @Mock ChatMessageRepository chatMessageRepository;
    @Mock ChatRoomRepository chatRoomRepository;
    @Mock ChatMemberRepository chatMemberRepository;
    @Mock UserRepository userRepository;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock IdGenerator idGenerator;
    @InjectMocks ChatServiceImpl service;

    private User user(Long id) {
        User u = User.builder().username("user" + id).email("u@t.com").nickname("닉네임" + id).password("pw").build();
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    private ChatRoom room(Long id) {
        ChatRoom r = ChatRoom.builder().name("방").build();
        ReflectionTestUtils.setField(r, "id", id);
        return r;
    }

    @Test
    @DisplayName("방 생성 시 방과 생성자 멤버를 저장하고 roomId를 반환한다")
    void createRoom_success() {
        // given
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L)));
        when(chatRoomRepository.save(any(ChatRoom.class))).thenReturn(room(10L));

        // when
        Long roomId = service.createRoom(ChatRoomCreate.builder().name("방").build(), 1L);

        // then
        assertThat(roomId).isEqualTo(10L);
        ArgumentCaptor<ChatMember> captor = ArgumentCaptor.forClass(ChatMember.class);
        verify(chatMemberRepository).save(captor.capture());
        assertThat(captor.getValue().getUser().getId()).isEqualTo(1L);
        assertThat(captor.getValue().getChatRoom().getId()).isEqualTo(10L);
        assertThat(captor.getValue().getIsActive()).isTrue();
    }

    @Test
    @DisplayName("방 생성 시 사용자가 없으면 UserException이 발생하고 저장하지 않는다")
    void createRoom_userNotFound() {
        when(userRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createRoom(ChatRoomCreate.builder().name("방").build(), 1L))
                .isInstanceOf(UserException.class);
        verify(chatRoomRepository, never()).save(any());
        verify(chatMemberRepository, never()).save(any());
    }

    @Test
    @DisplayName("메시지 전송 시 방이 없으면 ch002 예외가 발생한다")
    void sendMessage_roomNotFound() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L)));
        when(chatRoomRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sendMessage(ChatMessageRequest.builder().chatRoomId(5L).content("hi").build(), 1L))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ROOM_NOT_FOUND);
        verify(chatMessageRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("메시지 전송 시 비멤버면 ch003 예외가 발생하고 저장·발행하지 않는다")
    void sendMessage_notMember() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L)));
        when(chatRoomRepository.findById(5L)).thenReturn(Optional.of(room(5L)));
        when(chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(5L, 1L)).thenReturn(false);

        assertThatThrownBy(() -> service.sendMessage(ChatMessageRequest.builder().chatRoomId(5L).content("hi").build(), 1L))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
        verify(chatMessageRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("메시지 전송 시 멤버면 저장하고 커밋 후 발행할 이벤트를 발행한다")
    void sendMessage_member() {
        // given
        ChatRoom room = room(5L);
        User sender = user(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(chatRoomRepository.findById(5L)).thenReturn(Optional.of(room));
        when(chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(5L, 1L)).thenReturn(true);
        when(idGenerator.generateId()).thenReturn("uuid");
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(i -> {
            ChatMessage m = i.getArgument(0);
            ReflectionTestUtils.setField(m, "id", 100L);
            return m;
        });

        // when
        service.sendMessage(ChatMessageRequest.builder().chatRoomId(5L).content("안녕").build(), 1L);

        // then
        verify(chatMessageRepository).save(any(ChatMessage.class));
        ArgumentCaptor<ChatMessageResponse> captor = ArgumentCaptor.forClass(ChatMessageResponse.class);
        verify(eventPublisher).publishEvent(captor.capture());
        ChatMessageResponse event = captor.getValue();
        assertThat(event.getChatRoomId()).isEqualTo(5L);
        assertThat(event.getSenderId()).isEqualTo(1L);
        assertThat(event.getSenderName()).isEqualTo("닉네임1");   // 로그인 아이디 대신 닉네임을 보낸다
        assertThat(event.getContent()).isEqualTo("안녕");
        assertThat(event.getMessageUuid()).isEqualTo("uuid");
    }

    @Test
    @DisplayName("isMember는 리포지토리 결과를 그대로 반환한다")
    void isMember_delegates() {
        when(chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(5L, 1L)).thenReturn(true);
        when(chatMemberRepository.existsByChatRoomIdAndUserIdAndIsActiveTrue(5L, 2L)).thenReturn(false);

        assertThat(service.isMember(5L, 1L)).isTrue();
        assertThat(service.isMember(5L, 2L)).isFalse();
    }
}
