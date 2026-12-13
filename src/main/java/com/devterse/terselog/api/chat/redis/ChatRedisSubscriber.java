package com.devterse.terselog.api.chat.redis;

import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatRedisSubscriber implements MessageListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {

            //채널
            String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
            //채널방 id 추출
            Long roomId = ChatChannelType.ROOM.extractRoomId(channel);

            //WebSocket 경로 생성
            String webSocketPath = ChatChannelType.ROOM.getWebSocketPath(roomId);

            //JSON(UTF-8) 바이트를 그대로 역직렬화
            ChatMessageResponse dto = objectMapper.readValue(message.getBody(), ChatMessageResponse.class);

            messagingTemplate.convertAndSend(webSocketPath, dto);
        } catch (Exception e) {
            // 로그 줄은 고정 문구 + 클래스명. 진단을 위해 예외 객체를 넘기므로 스택에는 예외 메시지가 남는다
            // (이 경로의 입력은 서버가 직렬화해 발행한 값이라 사용자 입력이 그대로 담길 위험이 낮다고 보고 스택을 유지한다)
            log.error("채팅 메시지 전달 실패: {}", e.getClass().getName(), e);
        }
    }
}
