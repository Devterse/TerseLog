package com.devterse.terselog.api.chat.redis;

import com.devterse.terselog.api.chat.constants.MessageStatus;
import com.devterse.terselog.api.chat.constants.MessageType;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import com.devterse.terselog.support.RedisTestSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * 채팅 메시지의 Redis 왕복을 실제 빈(RedisTemplate·ObjectMapper·RedisMessageListenerContainer·ChatRedisSubscriber)으로 확인한다.
 * 전체 컨텍스트와 로컬 Redis가 필요하다. 웹소켓 전송 계층(SimpMessagingTemplate)만 목으로 바꿔 수신 결과를 잡는다.
 */
@SpringBootTest
class ChatRedisRoundTripRedisTest {

    @BeforeAll
    static void requireRedis() {
        // Redis가 없으면 컨텍스트를 띄우기 전에 건너뛴다(CI에서는 실패)
        RedisTestSupport.connectOrSkip().destroy();
    }

    @Autowired RedisTemplate<String, Object> redisTemplate;
    @Autowired ObjectMapper objectMapper;
    @Autowired ChatRedisPublisher publisher;
    @MockitoBean SimpMessagingTemplate messagingTemplate;

    private ChatMessageResponse message(Long roomId) {
        return ChatMessageResponse.builder()
                .messageUuid("uuid-" + roomId)
                .messageId(42L)
                .chatRoomId(roomId)
                .content("안녕하세요 \"따옴표\" 😀")
                .senderId(7L)
                .senderName("닉네임")
                .type(MessageType.TALK)
                .status(MessageStatus.DELIVERED)
                .createdAt(LocalDateTime.of(2026, 12, 12, 23, 5, 9, 123_000_000))
                .build();
    }

    @Test
    @DisplayName("Redis 값 직렬화 결과에는 @class가 없고 createdAt은 ISO 문자열이며, 같은 매퍼로 역직렬화하면 모든 필드가 보존된다")
    void serialize_noClassInfo_roundTripPreservesFields() throws Exception {
        // given
        ChatMessageResponse original = message(1L);

        // when
        @SuppressWarnings("unchecked")
        org.springframework.data.redis.serializer.RedisSerializer<Object> serializer =
                (org.springframework.data.redis.serializer.RedisSerializer<Object>) redisTemplate.getValueSerializer();
        byte[] bytes = serializer.serialize(original);
        String json = new String(bytes, StandardCharsets.UTF_8);
        ChatMessageResponse restored = objectMapper.readValue(bytes, ChatMessageResponse.class);

        // then
        assertThat(json).doesNotContain("@class");
        assertThat(json).contains("\"createdAt\":\"2026-12-12T23:05:09.123");
        assertThat(restored).usingRecursiveComparison().isEqualTo(original);
    }

    @Test
    @DisplayName("publisher가 실제 Redis로 발행하면 subscriber가 받아 /sub/chat/room/{id}로 필드·날짜가 보존된 DTO를 전달한다")
    void publish_toSubscriber_deliversToStompDestination() {
        // given: 다른 테스트·실행과 겹치지 않는 방 id
        long roomId = 9_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000L);
        ChatMessageResponse original = message(roomId);

        // when
        publisher.publish(original);

        // then: 비동기 리스너 스레드에서 전달되므로 기다린다
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, timeout(5000)).convertAndSend(eq("/sub/chat/room/" + roomId), payload.capture());
        assertThat(payload.getValue()).isInstanceOf(ChatMessageResponse.class);
        assertThat(payload.getValue()).usingRecursiveComparison().isEqualTo(original);
    }
}
