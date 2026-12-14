package com.devterse.terselog.api.chat.controller;

import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.security.WebSocketAuthInterceptor;
import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.security.ChatChannelInterceptor;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.config.WebSocketConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 실제 WebSocketConfig(@EnableWebSocketMessageBroker)가 만드는 SimpAnnotationMethodMessageHandler에
 * validator가 연결되어 @Valid @Payload가 동작하는지 DB/Redis 없이 확인한다.
 */
class ChatMessageValidationWiringTest {

    /** Boot의 WebMvcAutoConfiguration이 만드는 mvcValidator 빈을 @EnableWebMvc로 대신한다(Spring은 simpValidator에 이 빈을 재사용한다). */
    @Configuration
    @org.springframework.web.servlet.config.annotation.EnableWebMvc
    @Import(WebSocketConfig.class)
    static class TestConfig {
        @Bean WebSocketAuthInterceptor webSocketAuthInterceptor() { return mock(WebSocketAuthInterceptor.class); }
        @Bean ChatChannelInterceptor chatChannelInterceptor() { return mock(ChatChannelInterceptor.class); }
        @Bean com.devterse.terselog.api.chat.exception.StompErrorHandler stompErrorHandler() {
            return new com.devterse.terselog.api.chat.exception.StompErrorHandler(tools.jackson.databind.json.JsonMapper.builder().build());
        }
        @Bean ChatService chatService() { return mock(ChatService.class); }
        @Bean ChatController chatController(ChatService chatService) { return new ChatController(chatService); }
    }

    AnnotationConfigWebApplicationContext ctx;
    ChatService chatService;
    SimpAnnotationMethodMessageHandler handler;

    @BeforeEach
    void setUp() {
        ctx = new AnnotationConfigWebApplicationContext();
        ctx.setServletContext(new MockServletContext());
        ctx.register(TestConfig.class);
        ctx.refresh();
        chatService = ctx.getBean(ChatService.class);
        handler = ctx.getBean(SimpAnnotationMethodMessageHandler.class);
    }

    @AfterEach
    void tearDown() {
        ctx.close();
    }

    private Message<byte[]> send(String json) {
        CustomUserDetails details = CustomUserDetails.builder().userId(7L).username("u7")
                .password("pw").authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setDestination("/pub/chat/message");
        accessor.setSessionId("s1");
        accessor.setSessionAttributes(new java.util.HashMap<>());
        accessor.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
        accessor.setUser(new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(json.getBytes(StandardCharsets.UTF_8), accessor.getMessageHeaders());
    }

    private List<Message<?>> captureBroker() {
        List<Message<?>> captured = new java.util.concurrent.CopyOnWriteArrayList<>();
        ctx.getBean("brokerChannel", org.springframework.messaging.support.AbstractMessageChannel.class)
                .addInterceptor(new org.springframework.messaging.support.ChannelInterceptor() {
                    @Override
                    public Message<?> preSend(Message<?> m, org.springframework.messaging.MessageChannel c) {
                        captured.add(m);
                        return m;
                    }
                });
        return captured;
    }

    private void assertErrorSentToUser(List<Message<?>> captured, String code) {
        assertThat(captured).hasSize(1);
        SimpMessageHeaderAccessor h = SimpMessageHeaderAccessor.wrap(captured.get(0));
        assertThat(h.getDestination()).startsWith("/user/").endsWith("/queue/errors");
        assertThat(h.getSessionId()).isEqualTo("s1");
        assertThat(new String((byte[]) captured.get(0).getPayload(), StandardCharsets.UTF_8))
                .contains("\"code\":\"" + code + "\"").contains("\"success\":false");
    }

    @Test
    @DisplayName("검증 실패는 보낸 세션의 /user/queue/errors로 VALIDATION_ERROR가 전달된다")
    void validationError_sentToErrorQueue() {
        List<Message<?>> captured = captureBroker();

        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\" \"}"));

        assertErrorSentToUser(captured, com.devterse.terselog.api.common.constant.ResponseCode.VALIDATION_ERROR.getCode());
    }

    @Test
    @DisplayName("JSON 파싱 실패는 /user/queue/errors로 BAD_REQUEST가 전달된다")
    void malformedJson_sentToErrorQueue() {
        List<Message<?>> captured = captureBroker();

        handler.handleMessage(send("{not json"));

        assertErrorSentToUser(captured, com.devterse.terselog.api.common.constant.ResponseCode.BAD_REQUEST.getCode());
    }

    @Test
    @DisplayName("서비스가 CustomException을 던지면 /user/queue/errors로 그 코드가 전달된다")
    void businessException_sentToErrorQueue() {
        List<Message<?>> captured = captureBroker();
        doThrow(com.devterse.terselog.api.chat.exception.ChatException.accessDenied())
                .when(chatService).sendMessage(any(ChatMessageRequest.class), eq(7L));

        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"hi\"}"));

        assertErrorSentToUser(captured, com.devterse.terselog.api.chat.constants.ChatCode.CHAT_ACCESS_DENIED.getCode());
    }

    @Test
    @DisplayName("유효한 페이로드는 컨트롤러까지 전달된다(배선 자체 확인)")
    void validPayload_reachesService() {
        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"hi\"}"));

        verify(chatService).sendMessage(any(ChatMessageRequest.class), eq(7L));
    }

    @Test
    @DisplayName("content가 공백이면 @Valid 검증에 걸려 서비스가 호출되지 않는다")
    void blankContent_rejected() {
        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\" \"}"));

        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("chatRoomId가 null이면 @Valid 검증에 걸려 서비스가 호출되지 않는다")
    void nullRoomId_rejected() {
        handler.handleMessage(send("{\"content\":\"hi\"}"));

        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("content가 최대 길이(2000자)면 통과하고 2001자면 VALIDATION_ERROR로 거부된다")
    void contentLengthBoundary() {
        String max = "a".repeat(com.devterse.terselog.api.chat.entity.ChatMessage.CONTENT_MAX_LENGTH);
        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"" + max + "\"}"));
        verify(chatService).sendMessage(any(ChatMessageRequest.class), eq(7L));

        clearInvocations(chatService);
        List<Message<?>> captured = captureBroker();
        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"" + max + "a\"}"));

        verifyNoInteractions(chatService);
        assertErrorSentToUser(captured, com.devterse.terselog.api.common.constant.ResponseCode.VALIDATION_ERROR.getCode());
    }

    @Test
    @DisplayName("서비스에서 DataIntegrityViolationException이 나면 /user/queue/errors로 DATA_CONFLICT(1003)가 전달되고 DB 상세는 노출되지 않는다")
    void dataConflict_sentToErrorQueue() {
        List<Message<?>> captured = captureBroker();
        doThrow(new org.springframework.dao.DataIntegrityViolationException("Duplicate entry secret_detail"))
                .when(chatService).sendMessage(any(ChatMessageRequest.class), eq(7L));

        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"hi\"}"));

        assertErrorSentToUser(captured, com.devterse.terselog.api.common.constant.ResponseCode.DATA_CONFLICT.getCode());
        assertThat(new String((byte[]) captured.get(0).getPayload(), StandardCharsets.UTF_8)).doesNotContain("secret_detail");
    }

    @Test
    @DisplayName("OptimisticLockingFailureException도 DATA_CONFLICT로 전달된다")
    void optimisticLock_sentToErrorQueue() {
        List<Message<?>> captured = captureBroker();
        doThrow(new org.springframework.dao.OptimisticLockingFailureException("v"))
                .when(chatService).sendMessage(any(ChatMessageRequest.class), eq(7L));

        handler.handleMessage(send("{\"chatRoomId\":5,\"content\":\"hi\"}"));

        assertErrorSentToUser(captured, com.devterse.terselog.api.common.constant.ResponseCode.DATA_CONFLICT.getCode());
    }

    @Test
    @DisplayName("인바운드 채널 인터셉터는 인증(auth) → 채팅 규칙(chat) 순서로 등록된다")
    void inboundInterceptors_authBeforeChat() {
        // when
        org.springframework.messaging.support.AbstractMessageChannel inbound =
                ctx.getBean("clientInboundChannel", org.springframework.messaging.support.AbstractMessageChannel.class);

        // then
        // Spring이 붙이는 내부 인터셉터(UnsentDisconnect·Immutable)는 빼고, 우리 두 인터셉터의 상대 순서만 본다
        assertThat(inbound.getInterceptors())
                .filteredOn(i -> i instanceof WebSocketAuthInterceptor || i instanceof ChatChannelInterceptor)
                .containsExactly(ctx.getBean(WebSocketAuthInterceptor.class), ctx.getBean(ChatChannelInterceptor.class));
    }
}
