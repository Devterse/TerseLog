package com.devterse.terselog.api.post.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/** Redis 장애 정책(조회 기록은 fail-open)만 목으로 확인한다. 동작 자체는 PostViewRepositoryRedisTest. */
@ExtendWith(MockitoExtension.class)
class PostViewRepositoryTest {

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;

    @Test
    @DisplayName("Redis 오류 시 recordFirstView는 예외를 던지지 않고 false(조회수 미증가)를 반환한다")
    void recordFirstView_redisError() {
        // given
        PostViewRepository repository = new PostViewRepository(redisTemplate, Duration.ofHours(24));
        given(redisTemplate.opsForValue()).willReturn(valueOps);
        given(valueOps.setIfAbsent(any(), any(), any(Duration.class))).willThrow(new RedisConnectionFailureException("down"));

        // when, then
        assertThat(repository.recordFirstView(1L, "user:7")).isFalse();
    }
}
