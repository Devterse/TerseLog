package com.devterse.terselog.api.post.repository;

import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class PostViewRepositoryTest {

    private static final Duration TTL = Duration.ofHours(24);

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOperations;

    PostViewRepository repository;

    @BeforeEach
    void setUp() {
        repository = new PostViewRepository(redisTemplate, TTL);
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
    }

    @Test
    @DisplayName("TTL 안의 첫 조회면 기록을 남기고 true를 반환한다")
    void markViewed_first() {
        // given
        given(valueOperations.setIfAbsent("post:view:1:ip:1.2.3.4", "1", TTL)).willReturn(true);

        // when, then
        assertThat(repository.markViewed(1L, "ip:1.2.3.4")).isTrue();
    }

    @Test
    @DisplayName("이미 기록이 있으면 false를 반환한다")
    void markViewed_repeat() {
        // given
        given(valueOperations.setIfAbsent("post:view:1:user:7", "1", TTL)).willReturn(false);

        // when, then
        assertThat(repository.markViewed(1L, "user:7")).isFalse();
    }

    @Test
    @DisplayName("Redis 오류 시 예외를 던지지 않고 false(조회수 미증가)를 반환한다")
    void markViewed_redisError() {
        // given
        given(valueOperations.setIfAbsent("post:view:1:user:7", "1", TTL))
                .willThrow(new RedisConnectionFailureException("down"));

        // when, then
        assertThat(repository.markViewed(1L, "user:7")).isFalse();
    }
}
