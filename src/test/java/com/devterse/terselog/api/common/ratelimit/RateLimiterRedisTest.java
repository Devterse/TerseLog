package com.devterse.terselog.api.common.ratelimit;

import com.devterse.terselog.support.RedisTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트(Lua 스크립트 검증). Redis가 없으면 건너뛴다(CI에서는 실패). 임의 키만 쓰고 끝나면 지운다. */
class RateLimiterRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;

    RateLimiter rateLimiter;
    String key;

    @BeforeAll
    static void connect() {
        factory = RedisTestSupport.connectOrSkip();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    @AfterAll
    static void close() {
        if (factory != null) factory.destroy();
    }

    @BeforeEach
    void setUp() {
        rateLimiter = new RateLimiter(template);
        key = "test:" + ThreadLocalRandom.current().nextLong(1_000_000_000L);
    }

    @AfterEach
    void cleanUp() {
        template.delete(RateLimiter.KEY_PREFIX + key);
    }

    @Test
    @DisplayName("창 안에서 한도까지는 허용하고 넘으면 거부한다")
    void tryAcquire_limit() {
        for (int i = 0; i < 3; i++) {
            assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofMinutes(1))).as("%d번째", i + 1).isTrue();
        }
        assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofMinutes(1))).isFalse();
    }

    @Test
    @DisplayName("TTL은 창의 첫 요청에만 걸고 이후 요청으로 늘리지 않는다(고정 창)")
    void tryAcquire_fixedWindowTtl() throws InterruptedException {
        rateLimiter.tryAcquire(key, 10, Duration.ofSeconds(60));
        long first = template.getExpire(RateLimiter.KEY_PREFIX + key, TimeUnit.MILLISECONDS);
        Thread.sleep(50);

        rateLimiter.tryAcquire(key, 10, Duration.ofSeconds(60));
        long second = template.getExpire(RateLimiter.KEY_PREFIX + key, TimeUnit.MILLISECONDS);

        assertThat(first).isBetween(1L, 60_000L);
        assertThat(second).isLessThan(first);
    }

    @Test
    @DisplayName("창이 지나면 한도가 풀린다")
    void tryAcquire_windowExpires() throws InterruptedException {
        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofMillis(200))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofMillis(200))).isFalse();
        Thread.sleep(300);

        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofMillis(200))).isTrue();
    }

    @Test
    @DisplayName("TTL 없이 남은 키(비정상 상태)에는 TTL을 다시 걸어 영구 제한이 되지 않는다")
    void tryAcquire_keyWithoutTtl() {
        template.opsForValue().set(RateLimiter.KEY_PREFIX + key, "100");

        rateLimiter.tryAcquire(key, 10, Duration.ofMinutes(1));

        assertThat(template.getExpire(RateLimiter.KEY_PREFIX + key, TimeUnit.MILLISECONDS)).isPositive();
    }
}
