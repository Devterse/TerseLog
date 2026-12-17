package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository.ResetTokenOwner;
import com.devterse.terselog.support.RedisTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트. Redis가 없으면 건너뛴다(CI에서는 실패). 만든 토큰은 consume으로 지우거나 짧은 TTL로 사라진다. */
class PasswordResetTokenRepositoryRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    PasswordResetTokenRepository repository;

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
        repository = new PasswordResetTokenRepository(template);
    }

    @Test
    @DisplayName("발급한 토큰은 URL에 쓸 수 있는 43자이고, 한 번만 주인(회원 id·버전)을 돌려준다")
    void issueAndConsumeOnce() {
        String token = repository.issue(123L, 4, Duration.ofMinutes(1));

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(repository.consume(token)).contains(new ResetTokenOwner(123L, 4));
        assertThat(repository.consume(token)).isEmpty();
    }

    @Test
    @DisplayName("원문 토큰은 Redis 키·값에 남지 않고 TTL이 걸린다")
    void tokenIsHashed() {
        String token = repository.issue(123L, 0, Duration.ofMinutes(1));
        try {
            assertThat(template.hasKey(AuthConstants.REDIS_PASSWORD_RESET_TOKEN_PREFIX + token)).isFalse();
            var keys = template.keys(AuthConstants.REDIS_PASSWORD_RESET_TOKEN_PREFIX + "*");
            assertThat(keys).allSatisfy(k -> assertThat(k).doesNotContain(token));
            String hashedKey = keys.stream().filter(k -> "123:0".equals(template.opsForValue().get(k))).findFirst().orElseThrow();
            assertThat(template.getExpire(hashedKey, TimeUnit.SECONDS)).isBetween(1L, 60L);
        } finally {
            repository.consume(token);
        }
    }

    @Test
    @DisplayName("다른 토큰·만료된 토큰은 빈 값이다")
    void unknownOrExpired() throws InterruptedException {
        assertThat(repository.consume("not-issued-token")).isEmpty();
        String token = repository.issue(1L, 0, Duration.ofMillis(100));
        Thread.sleep(250);
        assertThat(repository.consume(token)).isEmpty();
    }
}
