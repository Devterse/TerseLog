package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.security.TokenHashUtil;
import com.devterse.terselog.support.RedisTestSupport;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RotatedToken;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 테스트 전용 Redis 컨테이너로 확인하는 통합 테스트.
 * 테스트 키는 고유한 userId(임의 큰 수)·UUID 토큰만 쓰고, 끝나면 삭제한다.
 */
class RefreshTokenRepositoryRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    RefreshTokenRepository repository;
    Long userId;
    static final Instant START = Instant.ofEpochSecond(1_700_000_000L);
    final java.util.List<String> usedTokens = new java.util.ArrayList<>();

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
        repository = new RefreshTokenRepository(template);
        userId = 9_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000L);
    }

    @AfterEach
    void cleanUp() {
        usedTokens.forEach(hash -> template.delete("refresh:used:" + hash));
        if (userId != null) {
            repository.deleteAllByUserId(userId);
            template.delete("refresh:ended:" + userId + ":1700000000");
        }
    }

    @Test
    @DisplayName("endSession: 토큰을 지우고 그 세션만 끝난 것으로 표시한다(TTL 있음, 재사용 표시는 남기지 않음)")
    void endSession() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));

        repository.endSession(t, Duration.ofSeconds(10));

        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
        assertThat(repository.findRotated(t)).isEmpty();
        assertThat(repository.isSessionEnded(owner(userId))).isTrue();
        assertThat(repository.isSessionEnded(new RefreshTokenOwner(userId, 2, START.plusSeconds(1)))).as("다른 기기 세션").isFalse();
        assertThat(template.getExpire("refresh:ended:" + userId + ":1700000000")).isBetween(1L, 10L);
    }

    @Test
    @DisplayName("endSession: 갱신 응답을 못 받아 이미 폐기된 토큰으로 로그아웃해도 그 세션을 끝난 것으로 표시한다")
    void endSession_rotatedToken() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));
        usedTokens.add(h(t));
        repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5));

        repository.endSession(t, Duration.ofSeconds(10));

        assertThat(repository.isSessionEnded(owner(userId))).isTrue();
    }

    @Test
    @DisplayName("endSession: 모르는 토큰이거나 표시 시간이 0이면 표시 없이 끝난다")
    void endSession_unknownOrZeroTtl() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));

        repository.endSession(token(), Duration.ofSeconds(10));
        repository.endSession(t, Duration.ZERO);

        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
        assertThat(repository.isSessionEnded(owner(userId))).isFalse();
    }

    private RefreshTokenOwner owner(Long id) {
        return new RefreshTokenOwner(id, 2, START);
    }

    private static String h(String token) {
        return TokenHashUtil.sha256Hex(token);
    }

    private String token() {
        return UUID.randomUUID().toString();
    }

    @Test
    @DisplayName("issue는 토큰 키와 회원 Set에 TTL을 설정한다")
    void issue_setsTtl() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));

        assertThat(template.opsForValue().get("refresh:" + h(t))).isEqualTo(userId + ":2:1700000000");
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, h(t))).isTrue();
        assertThat(template.getExpire("refresh:" + h(t))).isBetween(1L, 600L);
        assertThat(template.getExpire("refresh:user:" + userId)).isBetween(1L, 600L);
    }

    @Test
    @DisplayName("deleteAndGetOwner는 userId를 와 버전을 반환하고 토큰 키와 Set 멤버를 제거한다")
    void deleteAndGetOwner() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));

        assertThat(repository.deleteAndGetOwner(t)).contains(owner(userId));

        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, h(t))).isFalse();
        assertThat(repository.deleteAndGetOwner(t)).isEmpty();
    }

    @Test
    @DisplayName("같은 토큰으로 동시에 20번 요청해도 정확히 한 번만 성공한다(GETDEL 원자성)")
    void deleteAndGetOwner_atomic() throws Exception {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    Optional<RefreshTokenOwner> r = repository.deleteAndGetOwner(t);
                    if (r.isPresent()) success.incrementAndGet();
                    return null;
                });
            }
            ready.await();
            go.countDown();
        } finally {
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(success.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("deleteAllByUserId는 회원의 모든 토큰과 Set을 지우고 다른 회원 토큰은 유지한다")
    void deleteAllByUserId() {
        Long other = userId + 1;
        String a = repository.issue(owner(userId), Duration.ofMinutes(10));
        String b = repository.issue(owner(userId), Duration.ofMinutes(10));
        String c = repository.issue(owner(other), Duration.ofMinutes(10));
        try {
            repository.deleteAllByUserId(userId);

            assertThat(template.hasKey("refresh:" + h(a))).isFalse();
            assertThat(template.hasKey("refresh:" + h(b))).isFalse();
            assertThat(template.hasKey("refresh:user:" + userId)).isFalse();
            assertThat(template.hasKey("refresh:" + h(c))).isTrue();
        } finally {
            repository.deleteAllByUserId(other);
        }
    }

    @Test
    @DisplayName("issue를 다시 호출하면 Set TTL이 갱신된다")
    void issue_refreshesSetTtl() {
        repository.issue(owner(userId), Duration.ofSeconds(30));
        repository.issue(owner(userId), Duration.ofMinutes(10));

        assertThat(template.getExpire("refresh:user:" + userId)).isGreaterThan(30L);
    }

    @Test
    @DisplayName("더 짧은 TTL로 다시 저장해도 Set TTL은 줄지 않는다")
    void issue_shorterTtlDoesNotShrinkSetTtl() {
        repository.issue(owner(userId), Duration.ofMinutes(10));
        repository.issue(owner(userId), Duration.ofSeconds(30));

        assertThat(template.getExpire("refresh:user:" + userId)).isGreaterThan(30L);
    }

    @Test
    @DisplayName("issue는 회원 Set에서 값 키가 이미 사라진(만료된) 토큰 멤버만 정리한다")
    void issue_removesExpiredMembers() {
        // given: 살아 있는 토큰 1개, 값 키가 없는 멤버 2개
        String alive = repository.issue(owner(userId), Duration.ofMinutes(10));
        String stale1 = h(token());
        String stale2 = h(token());
        template.opsForSet().add("refresh:user:" + userId, stale1, stale2);
        assertThat(template.opsForSet().members("refresh:user:" + userId)).hasSize(3);

        // when
        String fresh = repository.issue(owner(userId), Duration.ofMinutes(10));

        // then
        assertThat(template.opsForSet().members("refresh:user:" + userId)).containsExactlyInAnyOrder(h(alive), h(fresh));
        assertThat(template.hasKey("refresh:" + h(alive))).isTrue();
        assertThat(template.hasKey("refresh:" + h(fresh))).isTrue();
    }

    @Test
    @DisplayName("issue는 Set이 비어 있어도 정상 동작하고 다른 회원의 Set은 건드리지 않는다")
    void issue_emptySet_andOtherUserUntouched() {
        Long other = userId + 1;
        String otherStale = token();
        template.opsForSet().add("refresh:user:" + other, otherStale);
        try {
            repository.issue(owner(userId), Duration.ofMinutes(10));

            assertThat(template.opsForSet().members("refresh:user:" + userId)).hasSize(1);
            assertThat(template.opsForSet().isMember("refresh:user:" + other, otherStale)).isTrue();
        } finally {
            template.delete("refresh:user:" + other);
        }
    }

    @Test
    @DisplayName("2칸 옛 형식 값은 GETDEL로 지워지지만 무효로 처리된다")
    void deleteAndGetOwner_legacyValueInvalid() {
        String t = token();
        template.opsForValue().set("refresh:" + h(t), userId + ":2", Duration.ofMinutes(1));

        assertThat(repository.deleteAndGetOwner(t)).isEmpty();
        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
    }

    @Test
    @DisplayName("rotateAndGetOwner: 값을 반환하며 토큰 키·Set 멤버를 지우고 used 키에 폐기ms:토큰 값을 TTL과 함께 남긴다")
    void rotateAndGetOwner() {
        Instant at = Instant.ofEpochMilli(1_700_000_123_456L);
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));
        usedTokens.add(h(t));

        Optional<RefreshTokenOwner> result = repository.rotateAndGetOwner(t, at, Duration.ofMinutes(5));

        assertThat(result).contains(owner(userId));
        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, h(t))).isFalse();
        assertThat(template.opsForValue().get("refresh:used:" + h(t))).isEqualTo("1700000123456:" + userId + ":2:1700000000");
        assertThat(template.getExpire("refresh:used:" + h(t))).isBetween(1L, 300L);
        assertThat(repository.findRotated(t)).contains(new RotatedToken(owner(userId), at));
    }

    @Test
    @DisplayName("rotateAndGetOwner: 값이 없으면 빈 값이고 used 키를 만들지 않는다")
    void rotateAndGetOwner_absent() {
        String t = token();
        usedTokens.add(h(t));

        assertThat(repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5))).isEmpty();
        assertThat(template.hasKey("refresh:used:" + h(t))).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"7:2", "a:b:c", "1:2:3:4", "", "1:2:", ":2:3", "1: 2:3", "99999999999999999999:1:1"})
    @DisplayName("rotateAndGetOwner: 값 형식이 깨졌으면 빈 값이고 토큰 키는 지워지며, 다시 와도 재사용으로 판정되지 않는다")
    void rotateAndGetOwner_malformed(String raw) {
        String t = token();
        usedTokens.add(h(t));
        template.opsForValue().set("refresh:" + h(t), raw, Duration.ofMinutes(1));

        assertThat(repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5))).isEmpty();
        assertThat(template.hasKey("refresh:" + h(t))).isFalse();
        assertThat(repository.findRotated(t)).isEmpty();
    }

    @Test
    @DisplayName("rotateAndGetOwner: 부호 있는 값(+{userId}:3:...)도 받아들인다")
    void rotateAndGetOwner_signedValue() {
        String t = token();
        usedTokens.add(h(t));
        template.opsForValue().set("refresh:" + h(t), "+" + userId + ":3:1700000000", Duration.ofMinutes(1));

        Optional<RefreshTokenOwner> result = repository.rotateAndGetOwner(t, Instant.ofEpochMilli(1_700_000_123_456L), Duration.ofMinutes(5));

        assertThat(result).contains(new RefreshTokenOwner(userId, 3, START));
        // Lua가 값을 그대로 표시에 붙이므로 "+" 부호가 남고, RotatedToken 파서도 같은 부호를 받아들인다
        assertThat(repository.findRotated(t)).contains(new RotatedToken(new RefreshTokenOwner(userId, 3, START), Instant.ofEpochMilli(1_700_000_123_456L)));
    }

    @Test
    @DisplayName("rotateAndGetOwner: 같은 토큰으로 동시에 호출하면 하나만 값을 받고 used 키는 항상 남는다")
    void rotateAndGetOwner_concurrent() throws Exception {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));
        usedTokens.add(h(t));
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();
        java.util.List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5)).isPresent()) {
                    winners.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(winners.get()).isEqualTo(1);
        assertThat(repository.findRotated(t)).isPresent();
    }

    @Test
    @DisplayName("deleteAndGetOwner(로그아웃 경로)는 폐기 표시를 남기지 않는다")
    void deleteAndGetOwner_leavesNoUsedMark() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));

        repository.deleteAndGetOwner(t);

        assertThat(repository.findRotated(t)).isEmpty();
        assertThat(template.hasKey("refresh:used:" + h(t))).isFalse();
    }

    @Test
    @DisplayName("issue 후 Redis의 어떤 키·Set 멤버·값에도 토큰 원문이 없다(해시 키만 있다), rotate 후 used 키도 마찬가지다")
    void rawTokenNeverStored() {
        String t = repository.issue(owner(userId), Duration.ofMinutes(10));
        usedTokens.add(h(t));

        assertThat(t).hasSize(43);
        assertThat(template.hasKey("refresh:" + t)).isFalse();
        assertThat(template.hasKey("refresh:" + h(t))).isTrue();
        assertThat(template.opsForSet().members("refresh:user:" + userId)).containsExactly(h(t)).doesNotContain(t);

        repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5));

        assertThat(template.hasKey("refresh:used:" + t)).isFalse();
        assertThat(template.hasKey("refresh:used:" + h(t))).isTrue();
        assertThat(template.keys("*" + t + "*")).isEmpty();
    }

    @Test
    @DisplayName("deleteRotated: 폐기 표시 키를 지우고, 없는 키에 호출해도 예외가 없다")
    void deleteRotated() {
        String t = token();
        usedTokens.add(h(t));
        template.opsForValue().set("refresh:used:" + h(t), System.currentTimeMillis() + ":" + userId + ":2:1700000000", Duration.ofMinutes(5));
        assertThat(template.hasKey("refresh:used:" + h(t))).isTrue();

        repository.deleteRotated(t);

        assertThat(template.hasKey("refresh:used:" + h(t))).isFalse();
        assertThat(repository.findRotated(t)).isEmpty();
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> repository.deleteRotated(token()));
    }
}
