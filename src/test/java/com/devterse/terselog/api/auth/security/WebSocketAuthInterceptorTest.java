package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.chat.constants.ChatCode;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.junit.jupiter.params.provider.ValueSource;
import com.devterse.terselog.api.auth.constants.AuthConstants;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import java.util.HashMap;
import java.util.Map;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebSocketAuthInterceptorTest {

    @Mock CustomUserDetailsService customUserDetailsService;
    @Mock ChatService chatService;
    @Mock MessageChannel channel;
    @InjectMocks WebSocketAuthInterceptor interceptor;

    private Message<byte[]> message(StompCommand command, String destination, Long userId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setLeaveMutable(true);
        if (destination != null) accessor.setDestination(destination);
        if (userId != null) {
            CustomUserDetails details = CustomUserDetails.builder().userId(userId).username("u" + userId).password("pw")
                    .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
            accessor.setUser(new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    @DisplayName("방 멤버가 구독하면 통과한다")
    void subscribe_member() {
        when(chatService.isMember(5L, 1L)).thenReturn(true);
        Message<byte[]> msg = message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", 1L);

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
    }

    @Test
    @DisplayName("비멤버가 구독하면 ChatException(ch003)이 발생한다")
    void subscribe_notMember() {
        when(chatService.isMember(5L, 1L)).thenReturn(false);

        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", 1L), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
    }

    @Test
    @DisplayName("Principal이 없으면 ChatException이 발생하고 isMember는 호출되지 않는다")
    void subscribe_noUser() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", null), channel))
                .isInstanceOf(ChatException.class);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("패턴 경로 구독은 ChatException이 발생하고 isMember는 호출되지 않는다")
    void subscribe_pattern() {
        for (String dest : List.of("/sub/**", "/sub/chat/room/*", "/sub/chat/room/abc")) {
            assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, dest, 1L), channel))
                    .isInstanceOf(ChatException.class);
        }
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, null, 1L), channel))
                .isInstanceOf(ChatException.class);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("인증 사용자가 /user/queue/errors를 구독하면 통과하고 멤버 확인은 하지 않는다")
    void subscribe_errorQueue_authenticated() {
        Message<byte[]> msg = message(StompCommand.SUBSCRIBE, "/user/queue/errors", 1L);

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("사용자가 없으면 /user/queue/errors 구독은 ChatException(ch003)이 발생한다")
    void subscribe_errorQueue_noUser() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/user/queue/errors", null), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/user/user2/queue/errors", "/user/queue/errors/", "/queue/errors", "/queue/errors-user123",
            "/user/queue/*", "/user/queue/errors2", "/user/**", "/user/queue/errors-user123", "/user/queue"})
    @DisplayName("오류 큐와 정확히 일치하지 않는 user/queue 계열 구독은 ChatException이 발생한다")
    void subscribe_errorQueueLookalike_denied(String dest) {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, dest, 1L), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/user/queue/errors", "/queue/errors"})
    @DisplayName("오류 큐로 SEND하면 ChatException(ch003)이 발생한다")
    void send_errorQueue_denied(String dest) {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, dest, 1L), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
    }

    @Test
    @DisplayName("SEND가 /pub/ 애플리케이션 경로면 통과한다")
    void send_appDestination_passes() {
        Message<byte[]> msg = message(StompCommand.SEND, "/pub/chat/message", 1L);

        assertThatCode(() -> assertThat(interceptor.preSend(msg, channel)).isSameAs(msg)).doesNotThrowAnyException();
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("SEND가 브로커 경로(/sub/...)면 ChatException(ch003)이 발생한다")
    void send_brokerDestination_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, "/sub/chat/room/5", 1L), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("SEND destination이 null이면 ChatException이 발생한다")
    void send_nullDestination_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, null, 1L), channel))
                .isInstanceOf(ChatException.class);
    }

    @Test
    @DisplayName("SEND destination이 /pubX/ 처럼 prefix만 비슷하면 ChatException이 발생한다")
    void send_similarPrefix_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, "/pubX/chat", 1L), channel))
                .isInstanceOf(ChatException.class);
    }

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"MESSAGE", "CONNECTED", "RECEIPT", "ERROR"})
    @DisplayName("서버 전용 명령은 ChatException(ch003)이 발생하고 chatService는 호출되지 않는다")
    void serverOnlyCommand_denied(StompCommand command) {
        Message<byte[]> msg = message(command, "/sub/chat/room/1", 1L);

        assertThatThrownBy(() -> interceptor.preSend(msg, channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
        verifyNoInteractions(chatService, customUserDetailsService);
    }

    @Test
    @DisplayName("heartbeat 메시지는 예외 없이 그대로 반환된다")
    void heartbeat_passes() {
        StompHeaderAccessor accessor = StompHeaderAccessor.createForHeartbeat();
        accessor.setLeaveMutable(true);
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        verifyNoInteractions(chatService, customUserDetailsService);
    }

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"UNSUBSCRIBE", "DISCONNECT", "ACK", "NACK"})
    @DisplayName("UNSUBSCRIBE, DISCONNECT, ACK, NACK는 통과한다")
    void allowedCommands_pass(StompCommand command) {
        Message<byte[]> msg = message(command, null, 1L);

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        verifyNoInteractions(chatService);
    }

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"CONNECT", "STOMP"})
    @DisplayName("CONNECT와 STOMP는 세션의 userId로 사용자를 로드해 Principal을 설정한다")
    void connect_setsUser(StompCommand command) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setLeaveMutable(true);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put(AuthConstants.USER_ID, 7L);
        attrs.put(AuthConstants.TOKEN_VERSION, 0);
        accessor.setSessionAttributes(attrs);
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        CustomUserDetails details = CustomUserDetails.builder().userId(7L).username("alice").password("pw")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
        when(customUserDetailsService.loadUserById(7L)).thenReturn(details);

        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isSameAs(msg);
        verify(customUserDetailsService).loadUserById(7L);
        assertThat(accessor.getUser()).isInstanceOf(Authentication.class);
        assertThat(((Authentication) accessor.getUser()).getPrincipal()).isSameAs(details);
    }

    @Test
    @DisplayName("CONNECT에 세션 userId가 없으면 사용자를 로드하지 않고 Principal도 설정되지 않는다")
    void connect_noUserId() {
        Message<byte[]> msg = message(StompCommand.CONNECT, null, null);

        interceptor.preSend(msg, channel);

        verifyNoInteractions(customUserDetailsService);
        assertThat(StompHeaderAccessor.wrap(msg).getUser()).isNull();
    }

    @Test
    @DisplayName("STOMP 헤더가 없는 메시지는 ChatException(ch003)이 발생한다")
    void noStompAccessor_denied() {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create();
        accessor.setDestination("/pub/chat/message");
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(msg, channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
    }

    private Message<byte[]> sessionMessage(StompCommand command, String destination, Object sessionVersion) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setLeaveMutable(true);
        if (destination != null) accessor.setDestination(destination);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put(AuthConstants.USER_ID, 7L);
        if (sessionVersion != null) attrs.put(AuthConstants.TOKEN_VERSION, sessionVersion);
        accessor.setSessionAttributes(attrs);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private CustomUserDetails userWithVersion(int version) {
        return CustomUserDetails.builder().userId(7L).username("alice").password("pw").tokenVersion(version)
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
    }

    @ParameterizedTest
    @CsvSource({"CONNECT,", "STOMP,", "SUBSCRIBE,/sub/chat/room/5", "SEND,/pub/chat/message"})
    @DisplayName("세션 tokenVersion이 현재 값과 다르면 CONNECT/STOMP/SUBSCRIBE/SEND 모두 ChatException(ch003)이 발생한다")
    void tokenVersionMismatch_denied(StompCommand command, String destination) {
        when(customUserDetailsService.loadUserById(7L)).thenReturn(userWithVersion(2));

        assertThatThrownBy(() -> interceptor.preSend(sessionMessage(command, destination, 1), channel))
                .isInstanceOf(ChatException.class)
                .extracting(e -> ((ChatException) e).getCodeData())
                .isEqualTo(ChatCode.CHAT_ACCESS_DENIED);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("세션에 tokenVersion 속성이 없으면 거부된다")
    void tokenVersionMissing_denied() {
        when(customUserDetailsService.loadUserById(7L)).thenReturn(userWithVersion(0));

        assertThatThrownBy(() -> interceptor.preSend(sessionMessage(StompCommand.CONNECT, null, null), channel))
                .isInstanceOf(ChatException.class);
    }

    @Test
    @DisplayName("tokenVersion이 같으면 SUBSCRIBE가 멤버 확인까지 진행되어 통과한다")
    void tokenVersionMatch_subscribePasses() {
        when(customUserDetailsService.loadUserById(7L)).thenReturn(userWithVersion(3));
        when(chatService.isMember(5L, 7L)).thenReturn(true);
        Message<byte[]> msg = sessionMessage(StompCommand.SUBSCRIBE, "/sub/chat/room/5", 3);
        // SUBSCRIBE는 세션 검증 후 Principal(accessor user)로 멤버를 확인하므로 user를 함께 설정한다
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(msg, StompHeaderAccessor.class);
        CustomUserDetails d = userWithVersion(3);
        accessor.setUser(new UsernamePasswordAuthenticationToken(d, null, d.getAuthorities()));

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
    }
}
