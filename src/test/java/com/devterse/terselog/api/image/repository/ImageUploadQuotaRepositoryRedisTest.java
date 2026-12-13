package com.devterse.terselog.api.image.repository;

import com.devterse.terselog.api.auth.repository.RedisTestSupport;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트(Lua 스크립트 검증). Redis가 없으면 건너뛴다(CI에서는 실패). 임의의 큰 userId 키만 쓰고 끝나면 지운다. */
class ImageUploadQuotaRepositoryRedisTest {

    static final long MAX_COUNT = 5;
    static final long MAX_BYTES = 1000;
    static JedisConnectionFactory factory;
    static StringRedisTemplate template;

    ImageUploadQuotaRepository repository;
    Long userId;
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
        repository = new ImageUploadQuotaRepository(template, MAX_COUNT, DataSize.ofBytes(MAX_BYTES), Duration.ofMinutes(10));
        userId = 8_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000_000L);
        key = "image:upload:" + userId;
    }

    @AfterEach
    void cleanUp() {
        if (key != null) template.delete(key);
    }

    private long field(String name) {
        Object v = template.opsForHash().get(key, name);
        return v == null ? 0L : Long.parseLong(v.toString());
    }

    @Test
    @DisplayName("예약하면 개수와 바이트가 늘고, 키가 없으면 isExhausted는 false다")
    void reserve_increments() {
        assertThat(repository.isExhausted(userId)).isFalse();

        assertThat(repository.tryReserve(userId, 300)).isTrue();
        assertThat(repository.tryReserve(userId, 200)).isTrue();

        assertThat(field("count")).isEqualTo(2);
        assertThat(field("bytes")).isEqualTo(500);
        assertThat(repository.isExhausted(userId)).isFalse();
    }

    @Test
    @DisplayName("개수 한도(5개)까지 허용하고 6번째는 거부하며, 거부된 예약은 값을 올리지 않는다")
    void reserve_countLimit() {
        for (int i = 0; i < MAX_COUNT; i++) {
            assertThat(repository.tryReserve(userId, 1)).as("%d번째", i + 1).isTrue();
        }

        assertThat(repository.tryReserve(userId, 1)).isFalse();

        assertThat(field("count")).isEqualTo(MAX_COUNT);
        assertThat(field("bytes")).isEqualTo(MAX_COUNT);
        assertThat(repository.isExhausted(userId)).isTrue();
    }

    @Test
    @DisplayName("바이트 한도를 넘는 예약은 거부하고 증가시키지 않으며, 한도와 정확히 같으면 허용한다")
    void reserve_bytesLimit() {
        assertThat(repository.tryReserve(userId, 600)).isTrue();

        assertThat(repository.tryReserve(userId, 401)).isFalse();
        assertThat(field("count")).isEqualTo(1);
        assertThat(field("bytes")).isEqualTo(600);

        assertThat(repository.tryReserve(userId, 400)).isTrue();
        assertThat(field("bytes")).isEqualTo(MAX_BYTES);
        assertThat(repository.isExhausted(userId)).isTrue();
        assertThat(repository.tryReserve(userId, 1)).isFalse();
    }

    @Test
    @DisplayName("한도가 가득 찬 키에 거부된 예약이 와도 TTL은 늘어나지 않는다")
    void reserve_rejectedDoesNotTouchTtl() {
        for (int i = 0; i < MAX_COUNT; i++) repository.tryReserve(userId, 1);
        template.expire(key, Duration.ofSeconds(100));

        assertThat(repository.tryReserve(userId, 1)).isFalse();

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 100L);
    }

    @Test
    @DisplayName("TTL은 첫 예약에서만 걸고 이후 예약은 늘리지 않는다")
    void reserve_ttlOnlyOnFirstCreate() {
        repository.tryReserve(userId, 10);
        long first = template.getExpire(key, TimeUnit.SECONDS);
        assertThat(first).isBetween(590L, 600L);

        template.expire(key, Duration.ofSeconds(100));
        repository.tryReserve(userId, 10);

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 100L);
    }

    @Test
    @DisplayName("TTL이 없는 키(비정상 상태)에는 예약 때 TTL을 건다")
    void reserve_setsTtlOnPersistentKey() {
        template.opsForHash().put(key, "count", "1");
        template.opsForHash().put(key, "bytes", "10");
        assertThat(template.getExpire(key)).isEqualTo(-1L);

        assertThat(repository.tryReserve(userId, 10)).isTrue();

        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 600L);
    }

    @Test
    @DisplayName("release는 예약한 개수와 바이트를 되돌린다")
    void release_decrements() {
        repository.tryReserve(userId, 300);
        repository.tryReserve(userId, 200);

        repository.release(userId, 200);

        assertThat(field("count")).isEqualTo(1);
        assertThat(field("bytes")).isEqualTo(300);
    }

    @Test
    @DisplayName("release 때 키가 없으면(만료) 아무것도 만들지 않는다")
    void release_missingKey_createsNothing() {
        repository.release(userId, 123);

        assertThat(template.hasKey(key)).isFalse();
    }

    @Test
    @DisplayName("동시에 예약해도 허용 건수는 개수 한도를 넘지 않는다")
    void reserve_concurrent_count() throws Exception {
        int threads = 40;
        AtomicInteger allowed = new AtomicInteger();
        runConcurrently(threads, () -> {
            if (repository.tryReserve(userId, 1)) allowed.incrementAndGet();
        });

        assertThat(allowed.get()).isEqualTo((int) MAX_COUNT);
        assertThat(field("count")).isEqualTo(MAX_COUNT);
        assertThat(field("bytes")).isEqualTo(MAX_COUNT);
    }

    @Test
    @DisplayName("동시에 예약해도 바이트 합계는 바이트 한도를 넘지 않는다")
    void reserve_concurrent_bytes() throws Exception {
        // 개수 한도(5)에 걸리지 않게 한도를 넉넉히 둔 저장소로, 300바이트씩 40건을 동시에 요청하면 3건만 허용된다
        ImageUploadQuotaRepository wide = new ImageUploadQuotaRepository(template, 1000, DataSize.ofBytes(MAX_BYTES), Duration.ofMinutes(10));
        AtomicInteger allowed = new AtomicInteger();
        runConcurrently(40, () -> {
            if (wide.tryReserve(userId, 300)) allowed.incrementAndGet();
        });

        assertThat(allowed.get()).isEqualTo(3);
        assertThat(field("bytes")).isEqualTo(900);
        assertThat(field("count")).isEqualTo(3);
    }

    private static void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    task.run();
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }
}
