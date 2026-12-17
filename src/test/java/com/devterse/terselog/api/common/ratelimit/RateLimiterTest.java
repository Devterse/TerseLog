package com.devterse.terselog.api.common.ratelimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class RateLimiterTest {

    @Test
    @DisplayName("Redis 오류 시에는 요청을 허용한다(fail-open)")
    void tryAcquire_redisDown_allows() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        given(template.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), anyString()))
                .willThrow(new RedisConnectionFailureException("down"));

        assertThat(new RateLimiter(template).tryAcquire("k", 1, Duration.ofMinutes(1))).isTrue();
    }
}
