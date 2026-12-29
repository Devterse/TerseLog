package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.repository.MailTokenRepository.MailTokenOwner;
import com.devterse.terselog.api.auth.security.TokenHashUtil;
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

/** 테스트 전용 Redis 컨테이너로 확인하는 통합 테스트. 만든 토큰은 consume으로 지우거나 짧은 TTL로 사라진다. */
class MailTokenRepositoryRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    MailTokenRepository repository;

    @BeforeAll
    static void connect() {
        factory = RedisTestSupport.connect();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    @AfterAll
    static void close() {
        if (factory != null) factory.destroy();
    }

    @BeforeEach
    void setUp() {
        repository = new MailTokenRepository(template);
    }

    @Test
    @DisplayName("발급한 토큰은 URL에 쓸 수 있는 43자이고, 한 번만 주인(회원 id·버전)을 돌려준다")
    void issueAndConsumeOnce() {
        String token = repository.issuePasswordReset(123L, 4, "user@example.com", Duration.ofMinutes(1));

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(repository.consumePasswordReset(token)).contains(new MailTokenOwner(123L, 4, TokenHashUtil.emailHash("user@example.com")));
        assertThat(repository.consumePasswordReset(token)).isEmpty();
    }

    @Test
    @DisplayName("원문 토큰은 Redis 키·값에 남지 않고 TTL이 걸린다")
    void tokenIsHashed() {
        String token = repository.issuePasswordReset(123L, 0, "user@example.com", Duration.ofMinutes(1));
        String expectedValue = "123:0:" + TokenHashUtil.emailHash("user@example.com");
        try {
            assertThat(template.hasKey(MailTokenRepository.PASSWORD_RESET_PREFIX + token)).isFalse();
            var keys = template.keys(MailTokenRepository.PASSWORD_RESET_PREFIX + "*");
            assertThat(keys).allSatisfy(k -> assertThat(k).doesNotContain(token));
            String hashedKey = keys.stream().filter(k -> expectedValue.equals(template.opsForValue().get(k))).findFirst().orElseThrow();
            assertThat(template.getExpire(hashedKey, TimeUnit.SECONDS)).isBetween(1L, 60L);
        } finally {
            repository.consumePasswordReset(token);
        }
    }

    @Test
    @DisplayName("다른 토큰·만료된 토큰은 빈 값이다")
    void unknownOrExpired() throws InterruptedException {
        assertThat(repository.consumePasswordReset("not-issued-token")).isEmpty();
        String token = repository.issuePasswordReset(1L, 0, "user@example.com", Duration.ofMillis(100));
        Thread.sleep(250);
        assertThat(repository.consumePasswordReset(token)).isEmpty();
    }

    @Test
    @DisplayName("저장 값은 \"{userId}:{tokenVersion}:{64자 hex}\"이고 이메일 원문은 들어 있지 않다")
    void valueFormat_noPlainEmail() {
        String token = repository.issuePasswordReset(123L, 2, "Secret.User@Example.com", Duration.ofMinutes(1));
        try {
            String key = MailTokenRepository.PASSWORD_RESET_PREFIX + TokenHashUtil.sha256Hex(token);
            String value = template.opsForValue().get(key);
            assertThat(value).matches("123:2:[0-9a-f]{64}");
            assertThat(value.toLowerCase()).doesNotContain("secret").doesNotContain("example");
        } finally {
            repository.consumePasswordReset(token);
        }
    }

    @Test
    @DisplayName("issuedFor는 대소문자·앞뒤 공백을 무시하고, 다른 이메일은 false다")
    void issuedFor() {
        String token = repository.issuePasswordReset(1L, 0, "User@Example.com", Duration.ofMinutes(1));
        MailTokenOwner owner = repository.consumePasswordReset(token).orElseThrow();

        assertThat(owner.issuedFor("user@example.com")).isTrue();
        assertThat(owner.issuedFor(" USER@EXAMPLE.COM ")).isTrue();
        assertThat(owner.issuedFor("other@example.com")).isFalse();
    }

    @Test
    @DisplayName("이메일 해시가 없는 옛 형식(\"1:0\")이나 깨진 값은 빈 값이고 키는 지워진다")
    void legacyOrBrokenValue_isInvalidAndConsumed() {
        for (String value : new String[]{"1:0", "abc:0:" + "a".repeat(64), "1:x:" + "a".repeat(64), "1:0:a:b"}) {
            String token = "legacy-" + java.util.UUID.randomUUID();
            String key = MailTokenRepository.PASSWORD_RESET_PREFIX + TokenHashUtil.sha256Hex(token);
            template.opsForValue().set(key, value, Duration.ofMinutes(1));

            assertThat(repository.consumePasswordReset(token)).as(value).isEmpty();
            assertThat(template.hasKey(key)).as(value).isFalse();
        }
    }

    @Test
    @DisplayName("이메일 인증 토큰도 해시만 저장하고, 한 번만 주인을 돌려주며, 발급한 이메일과만 맞는다")
    void emailVerification_issueAndConsumeOnce() {
        String token = repository.issueEmailVerification(7L, "Mixed@Case.test", Duration.ofMinutes(1));
        String key = MailTokenRepository.EMAIL_VERIFICATION_PREFIX + TokenHashUtil.sha256Hex(token);

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(template.opsForValue().get(key)).matches("7:0:[0-9a-f]{64}");
        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 60L);

        MailTokenOwner owner = repository.consumeEmailVerification(token).orElseThrow();
        assertThat(owner.userId()).isEqualTo(7L);
        assertThat(owner.issuedFor("mixed@case.test")).isTrue();
        assertThat(owner.issuedFor("other@case.test")).isFalse();
        assertThat(repository.consumeEmailVerification(token)).isEmpty();
    }

    @Test
    @DisplayName("용도가 다른 토큰은 서로 쓸 수 없고, 잘못 쓴 시도로 지워지지도 않는다")
    void tokensAreSeparatedByPurpose() {
        String verification = repository.issueEmailVerification(7L, "a@case.test", Duration.ofMinutes(1));
        String reset = repository.issuePasswordReset(7L, 0, "a@case.test", Duration.ofMinutes(1));

        assertThat(repository.consumePasswordReset(verification)).isEmpty();
        assertThat(repository.consumeEmailVerification(reset)).isEmpty();
        assertThat(repository.consumeEmailVerification(verification)).isPresent();
        assertThat(repository.consumePasswordReset(reset)).isPresent();
    }
}
