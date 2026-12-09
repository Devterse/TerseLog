package com.devterse.terselog.api.chat.redis;

import com.devterse.terselog.api.chat.dto.response.ChatMessageResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** DB/Redis 없이 가짜 트랜잭션 매니저로 @TransactionalEventListener(AFTER_COMMIT) 동작만 확인한다. */
class ChatRedisPublisherTransactionTest {

    @SuppressWarnings("unchecked")
    static final RedisTemplate<String, Object> REDIS = mock(RedisTemplate.class);

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean RedisTemplate<String, Object> redisTemplate() { return REDIS; }
        @Bean ChatRedisPublisher chatRedisPublisher(RedisTemplate<String, Object> t) { return new ChatRedisPublisher(t); }
        @Bean PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override protected Object doGetTransaction() { return new Object(); }
                @Override protected void doBegin(Object tx, TransactionDefinition def) { }
                @Override protected void doCommit(DefaultTransactionStatus status) { }
                @Override protected void doRollback(DefaultTransactionStatus status) { }
            };
        }
    }

    AnnotationConfigApplicationContext ctx;

    @BeforeEach
    void setUp() {
        ctx = new AnnotationConfigApplicationContext(Config.class);
        clearInvocations(REDIS);
    }

    @AfterEach
    void tearDown() { ctx.close(); }

    private ChatMessageResponse msg() {
        return ChatMessageResponse.builder().chatRoomId(5L).content("hi").build();
    }

    @Test
    @DisplayName("트랜잭션이 커밋되면 Redis 채널로 발행한다")
    void commit_publishes() {
        TransactionTemplate tt = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
        ApplicationEventPublisher publisher = ctx;

        tt.executeWithoutResult((TransactionStatus s) -> {
            publisher.publishEvent(msg());
            verify(REDIS, never()).convertAndSend(anyString(), any(Object.class)); // 커밋 전에는 발행하지 않는다
        });

        verify(REDIS).convertAndSend(eq("chat:room:5"), any(Object.class));
    }

    @Test
    @DisplayName("트랜잭션이 롤백되면 Redis로 발행하지 않는다")
    void rollback_doesNotPublish() {
        TransactionTemplate tt = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));

        tt.executeWithoutResult(s -> {
            ctx.publishEvent(msg());
            s.setRollbackOnly();
        });

        verify(REDIS, never()).convertAndSend(anyString(), any(Object.class));
    }
}
