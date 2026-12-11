package com.devterse.terselog.api.auth.repository;

import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트(Lua 스크립트 검증). Redis가 없으면 건너뛴다. */
class LoginAttemptRepositoryRedisTest {

    static final int MAX = 5;
    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    LoginAttemptRepository repository;
    String key;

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
        repository = new LoginAttemptRepository(template, MAX, Duration.ofMinutes(15));
        key = "login:fail:name:test-" + UUID.randomUUID();
    }

    @AfterEach
    void cleanUp() {
        if (key != null) template.delete(key);
    }

    @Test
    @DisplayName("max번째 시도까지 허용하고 max+1번째부터 잠긴다")
    void tryAttempt_boundary() {
        for (int i = 1; i <= MAX; i++) {
            assertThat(repository.tryAttempt(key)).as("%d번째", i).isTrue();
        }
        assertThat(repository.tryAttempt(key)).isFalse();
        assertThat(repository.tryAttempt(key)).isFalse();
    }

    @Test
    @DisplayName("허용된 시도마다 TTL을 다시 건다")
    void tryAttempt_refreshesTtl() {
        repository.tryAttempt(key);
        template.expire(key, Duration.ofSeconds(100));

        repository.tryAttempt(key);

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isGreaterThan(800);
    }

    @Test
    @DisplayName("잠긴 뒤의 시도는 TTL을 연장하지 않는다")
    void tryAttempt_lockedDoesNotExtendTtl() {
        for (int i = 0; i < MAX; i++) repository.tryAttempt(key);
        template.expire(key, Duration.ofSeconds(100));

        assertThat(repository.tryAttempt(key)).isFalse();

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 100L);
    }

    @Test
    @DisplayName("TTL이 없는 키에는 TTL을 설정한다")
    void tryAttempt_setsTtlOnPersistentKey() {
        template.opsForValue().set(key, "100");
        assertThat(template.getExpire(key)).isEqualTo(-1L);

        assertThat(repository.tryAttempt(key)).isFalse();

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 900L);
    }

    @Test
    @DisplayName("reset하면 키가 지워지고 다시 시도할 수 있다")
    void reset_clears() {
        for (int i = 0; i <= MAX; i++) repository.tryAttempt(key);
        assertThat(repository.tryAttempt(key)).isFalse();

        repository.reset(key);

        assertThat(template.hasKey(key)).isFalse();
        assertThat(repository.tryAttempt(key)).isTrue();
    }

    @Test
    @DisplayName("동시 40건 중 허용은 max건을 넘지 않는다")
    void tryAttempt_concurrent() throws Exception {
        int n = 40;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        try {
            var futures = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    if (repository.tryAttempt(key)) allowed.incrementAndGet();
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(allowed.get()).isEqualTo(MAX);
    }
}
