package com.devterse.terselog.api.chat.redis;

import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class ChatRedisPublisher {

    private final RedisTemplate<String, Object> redisTemplate;

    //메시지 저장 트랜잭션이 커밋된 뒤에만 발행한다(롤백된 메시지가 전달되지 않도록)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(ChatMessageResponse message) {
        String redisChannel = ChatChannelType.ROOM.getRedisChannel(message.getChatRoomId());
        redisTemplate.convertAndSend(redisChannel, message);     // Redis 채널에 메시지 발행
    }

}
