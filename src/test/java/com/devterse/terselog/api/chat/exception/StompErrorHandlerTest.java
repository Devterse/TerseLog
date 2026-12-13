package com.devterse.terselog.api.chat.exception;

import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.chat.constants.ChatCode;
import com.devterse.terselog.api.chat.exception.ChatException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class StompErrorHandlerTest {

    final ObjectMapper objectMapper = JsonMapper.builder().build();
    final StompErrorHandler handler = new StompErrorHandler(objectMapper);

    private Message<byte[]> clientMessage() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static Throwable delivery(String message, Throwable cause) {
        return new MessageDeliveryException(message).initCause(cause);
    }

    @Test
    @DisplayName("원인 사슬에 CustomException이 있으면 message 헤더에 코드, 본문에 ResponseDto JSON을 담는다")
    void customException_codeAndJson() throws Exception {
        Throwable wrapped = delivery("Failed to send message to ExecutorSubscribableChannel[clientInboundChannel]",
                AuthException.unauthorizedAccess());

        Message<byte[]> result = handler.handleClientMessageProcessingError(clientMessage(), wrapped);

        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(result);
        assertThat(accessor.getCommand()).isEqualTo(StompCommand.ERROR);
        assertThat(accessor.getMessage()).isEqualTo("a012");
        assertThat(accessor.getContentType()).hasToString("application/json");
        var json = objectMapper.readTree(new String(result.getPayload(), StandardCharsets.UTF_8));
        assertThat(json.get("code").asString()).isEqualTo("a012");
        assertThat(json.get("status").asInt()).isEqualTo(401);
        assertThat(new String(result.getPayload(), StandardCharsets.UTF_8)).doesNotContain("Exception", "Failed to send");
    }

    @Test
    @DisplayName("채팅 권한 오류는 ch003 코드로 전달한다")
    void chatException_ch003() {
        Message<byte[]> result = handler.handleClientMessageProcessingError(clientMessage(),
                delivery("x", new RuntimeException("wrap", ChatException.accessDenied())));

        assertThat(StompHeaderAccessor.wrap(result).getMessage()).isEqualTo("ch003");
        assertThat(new String(result.getPayload(), StandardCharsets.UTF_8)).contains("\"ch003\"");
        assertThat(ChatCode.CHAT_ACCESS_DENIED.getCode()).isEqualTo("ch003");
    }

    @Test
    @DisplayName("CustomException이 아닌 예외는 고정 문구만 보내고 본문·클래스명·메시지를 노출하지 않는다")
    void otherException_fixedMessage() {
        Message<byte[]> result = handler.handleClientMessageProcessingError(clientMessage(),
                delivery("Failed to send message to ExecutorSubscribableChannel",
                        new IllegalStateException("db password=secret")));

        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(result);
        assertThat(accessor.getCommand()).isEqualTo(StompCommand.ERROR);
        assertThat(accessor.getMessage()).isEqualTo("요청을 처리할 수 없습니다");
        assertThat(accessor.getMessage()).doesNotContain("IllegalState", "Executor", "secret");
        assertThat(result.getPayload()).isEmpty();
    }
}
