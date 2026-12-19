package com.devterse.terselog.api.auth.repository;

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
 * 실제 로컬 Redis(localhost:6379) 통합 테스트. Redis가 없으면 건너뛴다(CI에서는 실패, RedisTestSupport).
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
        repository = new RefreshTokenRepository(template);
        userId = 9_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000L);
    }

    @AfterEach
    void cleanUp() {
        usedTokens.forEach(t -> template.delete("refresh:used:" + t));
        if (userId != null) repository.deleteAllByUserId(userId);
    }

    private RefreshTokenOwner owner(Long id) {
        return new RefreshTokenOwner(id, 2, START);
    }

    private String token() {
        return UUID.randomUUID().toString();
    }

    @Test
    @DisplayName("save는 토큰 키와 회원 Set에 TTL을 설정한다")
    void save_setsTtl() {
        String t = token();

        repository.save(t, owner(userId), Duration.ofMinutes(10));

        assertThat(template.opsForValue().get("refresh:" + t)).isEqualTo(userId + ":2:1700000000");
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, t)).isTrue();
        assertThat(template.getExpire("refresh:" + t)).isBetween(1L, 600L);
        assertThat(template.getExpire("refresh:user:" + userId)).isBetween(1L, 600L);
    }

    @Test
    @DisplayName("deleteAndGetOwner는 userId를 와 버전을 반환하고 토큰 키와 Set 멤버를 제거한다")
    void deleteAndGetOwner() {
        String t = token();
        repository.save(t, owner(userId), Duration.ofMinutes(10));

        assertThat(repository.deleteAndGetOwner(t)).contains(owner(userId));

        assertThat(template.hasKey("refresh:" + t)).isFalse();
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, t)).isFalse();
        assertThat(repository.deleteAndGetOwner(t)).isEmpty();
    }

    @Test
    @DisplayName("같은 토큰으로 동시에 20번 요청해도 정확히 한 번만 성공한다(GETDEL 원자성)")
    void deleteAndGetOwner_atomic() throws Exception {
        String t = token();
        repository.save(t, owner(userId), Duration.ofMinutes(10));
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
        String a = token(), b = token(), c = token();
        repository.save(a, owner(userId), Duration.ofMinutes(10));
        repository.save(b, owner(userId), Duration.ofMinutes(10));
        repository.save(c, owner(other), Duration.ofMinutes(10));
        try {
            repository.deleteAllByUserId(userId);

            assertThat(template.hasKey("refresh:" + a)).isFalse();
            assertThat(template.hasKey("refresh:" + b)).isFalse();
            assertThat(template.hasKey("refresh:user:" + userId)).isFalse();
            assertThat(template.hasKey("refresh:" + c)).isTrue();
        } finally {
            repository.deleteAllByUserId(other);
        }
    }

    @Test
    @DisplayName("save를 다시 호출하면 Set TTL이 갱신된다")
    void save_refreshesSetTtl() {
        repository.save(token(), owner(userId), Duration.ofSeconds(30));
        repository.save(token(), owner(userId), Duration.ofMinutes(10));

        assertThat(template.getExpire("refresh:user:" + userId)).isGreaterThan(30L);
    }

    @Test
    @DisplayName("더 짧은 TTL로 다시 저장해도 Set TTL은 줄지 않는다")
    void save_shorterTtlDoesNotShrinkSetTtl() {
        repository.save(token(), owner(userId), Duration.ofMinutes(10));
        repository.save(token(), owner(userId), Duration.ofSeconds(30));

        assertThat(template.getExpire("refresh:user:" + userId)).isGreaterThan(30L);
    }

    @Test
    @DisplayName("save는 회원 Set에서 값 키가 이미 사라진(만료된) 토큰 멤버만 정리한다")
    void save_removesExpiredMembers() {
        // given: 살아 있는 토큰 1개, 값 키가 없는 멤버 2개
        String alive = token();
        String stale1 = token();
        String stale2 = token();
        repository.save(alive, owner(userId), Duration.ofMinutes(10));
        template.opsForSet().add("refresh:user:" + userId, stale1, stale2);
        assertThat(template.opsForSet().members("refresh:user:" + userId)).hasSize(3);

        // when
        String fresh = token();
        repository.save(fresh, owner(userId), Duration.ofMinutes(10));

        // then
        assertThat(template.opsForSet().members("refresh:user:" + userId)).containsExactlyInAnyOrder(alive, fresh);
        assertThat(template.hasKey("refresh:" + alive)).isTrue();
        assertThat(template.hasKey("refresh:" + fresh)).isTrue();
    }

    @Test
    @DisplayName("save는 Set이 비어 있어도 정상 동작하고 다른 회원의 Set은 건드리지 않는다")
    void save_emptySet_andOtherUserUntouched() {
        Long other = userId + 1;
        String otherStale = token();
        template.opsForSet().add("refresh:user:" + other, otherStale);
        try {
            repository.save(token(), owner(userId), Duration.ofMinutes(10));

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
        template.opsForValue().set("refresh:" + t, userId + ":2", Duration.ofMinutes(1));

        assertThat(repository.deleteAndGetOwner(t)).isEmpty();
        assertThat(template.hasKey("refresh:" + t)).isFalse();
    }

    @Test
    @DisplayName("rotateAndGetOwner: 값을 반환하며 토큰 키·Set 멤버를 지우고 used 키에 userId:폐기ms를 TTL과 함께 남긴다")
    void rotateAndGetOwner() {
        String t = token();
        usedTokens.add(t);
        Instant at = Instant.ofEpochMilli(1_700_000_123_456L);
        repository.save(t, owner(userId), Duration.ofMinutes(10));

        Optional<RefreshTokenOwner> result = repository.rotateAndGetOwner(t, at, Duration.ofMinutes(5));

        assertThat(result).contains(owner(userId));
        assertThat(template.hasKey("refresh:" + t)).isFalse();
        assertThat(template.opsForSet().isMember("refresh:user:" + userId, t)).isFalse();
        assertThat(template.opsForValue().get("refresh:used:" + t)).isEqualTo(userId + ":1700000123456");
        assertThat(template.getExpire("refresh:used:" + t)).isBetween(1L, 300L);
        assertThat(repository.findRotated(t)).contains(new RotatedToken(userId, at));
    }

    @Test
    @DisplayName("rotateAndGetOwner: 값이 없으면 빈 값이고 used 키를 만들지 않는다")
    void rotateAndGetOwner_absent() {
        String t = token();
        usedTokens.add(t);

        assertThat(repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5))).isEmpty();
        assertThat(template.hasKey("refresh:used:" + t)).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"7:2", "a:b:c", "1:2:3:4", "", "1:2:", ":2:3", "1: 2:3"})
    @DisplayName("rotateAndGetOwner: 값 형식이 깨졌으면 빈 값이고 토큰 키는 지워지며 used 키는 만들어지지 않는다")
    void rotateAndGetOwner_malformed(String raw) {
        String t = token();
        usedTokens.add(t);
        template.opsForValue().set("refresh:" + t, raw, Duration.ofMinutes(1));

        assertThat(repository.rotateAndGetOwner(t, Instant.now(), Duration.ofMinutes(5))).isEmpty();
        assertThat(template.hasKey("refresh:" + t)).isFalse();
        assertThat(template.hasKey("refresh:used:" + t)).isFalse();
    }

    @Test
    @DisplayName("rotateAndGetOwner: 부호 있는 값(+{userId}:3:...)도 Lua와 Java가 함께 받아들인다")
    void rotateAndGetOwner_signedValue() {
        String t = token();
        usedTokens.add(t);
        template.opsForValue().set("refresh:" + t, "+" + userId + ":3:1700000000", Duration.ofMinutes(1));

        Optional<RefreshTokenOwner> result = repository.rotateAndGetOwner(t, Instant.ofEpochMilli(1_700_000_123_456L), Duration.ofMinutes(5));

        assertThat(result).contains(new RefreshTokenOwner(userId, 3, START));
        // Lua가 값의 첫 구간을 그대로 쓰므로 표시는 "+{userId}:ms"이고, RotatedToken 파서도 같은 부호를 받아들인다
        assertThat(repository.findRotated(t)).contains(new RotatedToken(userId, Instant.ofEpochMilli(1_700_000_123_456L)));
    }

    @Test
    @DisplayName("rotateAndGetOwner: 같은 토큰으로 동시에 호출하면 하나만 값을 받고 used 키는 항상 남는다")
    void rotateAndGetOwner_concurrent() throws Exception {
        String t = token();
        usedTokens.add(t);
        repository.save(t, owner(userId), Duration.ofMinutes(10));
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
        String t = token();
        repository.save(t, owner(userId), Duration.ofMinutes(10));

        repository.deleteAndGetOwner(t);

        assertThat(repository.findRotated(t)).isEmpty();
        assertThat(template.hasKey("refresh:used:" + t)).isFalse();
    }

    @Test
    @DisplayName("deleteRotated: 폐기 표시 키를 지우고, 없는 키에 호출해도 예외가 없다")
    void deleteRotated() {
        String t = token();
        usedTokens.add(t);
        template.opsForValue().set("refresh:used:" + t, userId + ":" + System.currentTimeMillis(), Duration.ofMinutes(5));
        assertThat(template.hasKey("refresh:used:" + t)).isTrue();

        repository.deleteRotated(t);

        assertThat(template.hasKey("refresh:used:" + t)).isFalse();
        assertThat(repository.findRotated(t)).isEmpty();
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> repository.deleteRotated(token()));
    }
}
