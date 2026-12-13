package com.devterse.terselog.api.chat.redis;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import com.devterse.terselog.api.chat.constants.MessageStatus;
import com.devterse.terselog.api.chat.constants.MessageType;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import com.devterse.terselog.api.config.RedisConfig;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.Message;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class ChatRedisSubscriberTest {

    // Boot 기본 ObjectMapper와 같은 방식(Jackson 3 JsonMapper: java.time 기본 지원, 모듈 자동 탐색, 알 수 없는 속성 무시)
    private final ObjectMapper bootLikeMapper = JsonMapper.builder().findAndAddModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private ChatMessageResponse sample() {
        return ChatMessageResponse.builder()
                .messageUuid("uuid-1").messageId(7L).chatRoomId(5L)
                .content("안녕하세요 😀 한글 메시지").senderId(1L).senderName("홍길동")
                .type(MessageType.TALK).status(MessageStatus.DELIVERED)
                .createdAt(LocalDateTime.of(2026, 1, 2, 3, 4, 5)).build();
    }

    @Test
    @DisplayName("ChatMessageResponse를 직렬화·역직렬화(Boot 구성 ObjectMapper)해도 값이 보존된다")
    void roundTrip_bootLikeMapper() throws Exception {
        ChatMessageResponse src = sample();
        byte[] json = bootLikeMapper.writeValueAsBytes(src);

        ChatMessageResponse back = bootLikeMapper.readValue(json, ChatMessageResponse.class);

        assertThat(back).usingRecursiveComparison().isEqualTo(src);
    }

    @SuppressWarnings("unchecked")
    private byte[] serializeWithProdRedisConfig(ChatMessageResponse src) {
        RedisTemplate<String, Object> template = new RedisConfig()
                .redisTemplate(mock(RedisConnectionFactory.class), bootLikeMapper);
        RedisSerializer<Object> serializer = (RedisSerializer<Object>) template.getValueSerializer();
        return serializer.serialize(src);
    }

    @Test
    @DisplayName("회귀: Redis 발행 시 LocalDateTime 직렬화가 실패하지 않고(운영 RedisConfig 구성) 되읽으면 값이 같으며 @class가 없다")
    void roundTrip_redisSerializerOutput() throws Exception {
        ChatMessageResponse src = sample();

        byte[] json = serializeWithProdRedisConfig(src);

        assertThat(new String(json, StandardCharsets.UTF_8)).doesNotContain("@class");
        ChatMessageResponse back = bootLikeMapper.readValue(json, ChatMessageResponse.class);
        assertThat(back).usingRecursiveComparison().isEqualTo(src);
    }

    @Test
    @DisplayName("순수(설정 없는) Jackson 3 ObjectMapper로도 @Jacksonized 응답이 역직렬화된다")
    void deserialize_plainMapperWithJavaTimeOnly() throws Exception {
        ChatMessageResponse src = sample();
        byte[] json = serializeWithProdRedisConfig(src);
        ObjectMapper plain = JsonMapper.builder().build();

        ChatMessageResponse back = plain.readValue(json, ChatMessageResponse.class);

        assertThat(back).usingRecursiveComparison().isEqualTo(src);
    }

    @Test
    @DisplayName("구독자는 UTF-8 한글 본문을 깨짐 없이 WebSocket 경로로 전달한다")
    void onMessage_utf8_forwarded() throws Exception {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        ChatRedisSubscriber subscriber = new ChatRedisSubscriber(template, bootLikeMapper);
        Message message = mock(Message.class);
        when(message.getChannel()).thenReturn("chat:room:5".getBytes(StandardCharsets.UTF_8));
        when(message.getBody()).thenReturn(bootLikeMapper.writeValueAsBytes(sample()));

        subscriber.onMessage(message, null);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(template).convertAndSend(eq("/sub/chat/room/5"), captor.capture());
        ChatMessageResponse sent = (ChatMessageResponse) captor.getValue();
        assertThat(sent.getContent()).isEqualTo("안녕하세요 😀 한글 메시지");
        assertThat(sent.getSenderName()).isEqualTo("홍길동");
    }

    @Test
    @DisplayName("본문이 깨진 JSON이면 예외를 삼키고 전달하지 않는다")
    void onMessage_invalidBody_notForwarded() {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        ChatRedisSubscriber subscriber = new ChatRedisSubscriber(template, bootLikeMapper);
        Message message = mock(Message.class);
        when(message.getChannel()).thenReturn("chat:room:5".getBytes(StandardCharsets.UTF_8));
        when(message.getBody()).thenReturn("not-json".getBytes(StandardCharsets.UTF_8));

        subscriber.onMessage(message, null);

        verify(template, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    @DisplayName("전달 실패 로그 줄에는 고정 문구와 예외 클래스명만 있고 메시지 원문은 없다")
    void onMessage_failureLog_noBody(org.springframework.boot.test.system.CapturedOutput output) {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        ChatRedisSubscriber subscriber = new ChatRedisSubscriber(template, bootLikeMapper);
        Message message = mock(Message.class);
        when(message.getChannel()).thenReturn("chat:room:5".getBytes(StandardCharsets.UTF_8));
        when(message.getBody()).thenReturn("{\"content\":\"secret-chat-body\" bad".getBytes(StandardCharsets.UTF_8));

        subscriber.onMessage(message, null);

        String line = java.util.Arrays.stream(output.getAll().split("\\R")).filter(l -> l.contains("채팅 메시지 전달 실패")).findFirst().orElse("");
        assertThat(line).contains("채팅 메시지 전달 실패: tools.jackson").doesNotContain("secret-chat-body");
    }
}
