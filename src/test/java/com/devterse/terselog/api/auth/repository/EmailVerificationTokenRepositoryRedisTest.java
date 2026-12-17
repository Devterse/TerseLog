package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository.VerificationTokenOwner;
import com.devterse.terselog.support.RedisTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트. Redis가 없으면 건너뛴다(CI에서는 실패). 만든 토큰은 consume으로 지우거나 짧은 TTL로 사라진다. */
class EmailVerificationTokenRepositoryRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    EmailVerificationTokenRepository repository;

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
        repository = new EmailVerificationTokenRepository(template);
    }

    @Test
    @DisplayName("발급한 토큰은 한 번만 주인을 돌려주고, 발급한 이메일(대소문자 무시)과만 맞는다")
    void issueAndConsumeOnce() {
        String token = repository.issue(7L, "Mixed@Case.test", Duration.ofMinutes(1));

        Optional<VerificationTokenOwner> owner = repository.consume(token);

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(owner).get().extracting(VerificationTokenOwner::userId).isEqualTo(7L);
        assertThat(owner.get().issuedFor("mixed@case.test")).isTrue();
        assertThat(owner.get().issuedFor("other@case.test")).isFalse();
        assertThat(repository.consume(token)).isEmpty();
    }

    @Test
    @DisplayName("Redis에는 토큰 원문과 이메일 원문을 저장하지 않는다")
    void storesOnlyHashes() {
        String token = repository.issue(8L, "secret@mail.test", Duration.ofSeconds(30));

        assertThat(template.hasKey(AuthConstants.REDIS_EMAIL_VERIFICATION_TOKEN_PREFIX + token)).isFalse();
        var keys = template.keys(AuthConstants.REDIS_EMAIL_VERIFICATION_TOKEN_PREFIX + "*");
        assertThat(keys).isNotNull();
        assertThat(keys.stream().map(k -> template.opsForValue().get(k))).noneMatch(v -> v != null && v.contains("secret@mail.test"));
        repository.consume(token);
    }

    @Test
    @DisplayName("없는 토큰은 빈 값이다")
    void unknownToken() {
        assertThat(repository.consume("unknown-token")).isEmpty();
    }
}
