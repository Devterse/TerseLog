package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 로컬 Redis(localhost:6379) 통합 테스트. Redis가 없으면 건너뛴다.
 * 테스트 키는 고유한 userId(임의 큰 수)·UUID 토큰만 쓰고, 끝나면 삭제한다.
 */
class RefreshTokenRepositoryRedisTest {

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    RefreshTokenRepository repository;
    Long userId;

    @BeforeAll
    static void connect() {
        factory = new JedisConnectionFactory(new RedisStandaloneConfiguration("localhost", 6379));
        factory.afterPropertiesSet();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        boolean up;
        try {
            up = "PONG".equalsIgnoreCase(template.getConnectionFactory().getConnection().ping());
        } catch (Exception e) {
            up = false;
        }
        Assumptions.assumeTrue(up, "로컬 Redis가 없어 건너뜁니다.");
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
        if (userId != null) repository.deleteAllByUserId(userId);
    }

    private RefreshTokenOwner owner(Long id) {
        return new RefreshTokenOwner(id, 2);
    }

    private String token() {
        return UUID.randomUUID().toString();
    }

    @Test
    @DisplayName("save는 토큰 키와 회원 Set에 TTL을 설정한다")
    void save_setsTtl() {
        String t = token();

        repository.save(t, owner(userId), Duration.ofMinutes(10));

        assertThat(template.opsForValue().get("refresh:" + t)).isEqualTo(userId + ":2");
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
}
