package com.devterse.terselog.api.post.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;

/** Redis 장애 정책(조회 기록은 fail-open, 반영은 호출자에게 던짐)만 목으로 확인한다. 동작 자체는 PostViewRepositoryRedisTest. */
@ExtendWith(MockitoExtension.class)
class PostViewRepositoryTest {

    @Mock StringRedisTemplate redisTemplate;

    @Test
    @DisplayName("Redis 오류 시 recordView는 예외를 던지지 않고 0(조회수 미증가)을 반환한다")
    void recordView_redisError() {
        // given
        PostViewRepository repository = new PostViewRepository(redisTemplate, Duration.ofHours(24));
        given(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .willThrow(new RedisConnectionFailureException("down"));

        // when, then
        assertThat(repository.recordView(1L, "user:7")).isZero();
    }

    @Test
    @DisplayName("Redis 오류 시 drainPending은 예외를 그대로 던진다(호출자가 다음 주기에 재시도)")
    void drainPending_redisError() {
        // given
        PostViewRepository repository = new PostViewRepository(redisTemplate, Duration.ofHours(24));
        given(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .willThrow(new RedisConnectionFailureException("down"));

        // when, then
        assertThatThrownBy(() -> repository.drainPending(10)).isInstanceOf(RedisConnectionFailureException.class);
    }
}
