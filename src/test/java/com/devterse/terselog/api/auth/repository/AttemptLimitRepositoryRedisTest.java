package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.support.RedisTestSupport;

import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 로컬 Redis 통합 테스트(Lua 스크립트 검증). Redis가 없으면 건너뛴다(CI에서는 실패, RedisTestSupport). */
class AttemptLimitRepositoryRedisTest {

    static final int MAX = 5;
    static final int IP_MAX = 3;
    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    AttemptLimitRepository repository;
    String key;
    String ip;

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
        repository = new AttemptLimitRepository(template, MAX, Duration.ofMinutes(15), IP_MAX);
        key = "login:fail:name:test-" + UUID.randomUUID();
        ip = "test-ip-" + UUID.randomUUID();
    }

    @AfterEach
    void cleanUp() {
        if (key != null) template.delete(key);
        if (ip != null) template.delete(AttemptLimitRepository.ipKey(ip));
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

    @Test
    @DisplayName("attempt는 한도를 처음 넘는 시도만 LOCKED_NOW, 이후는 LOCKED다")
    void attempt_lockedNowOnlyOnce() {
        for (int i = 1; i <= MAX; i++) {
            assertThat(repository.attempt(key)).isEqualTo(AttemptLimitRepository.AttemptResult.ALLOWED);
        }
        assertThat(repository.attempt(key)).isEqualTo(AttemptLimitRepository.AttemptResult.LOCKED_NOW);
        assertThat(repository.attempt(key)).isEqualTo(AttemptLimitRepository.AttemptResult.LOCKED);
        assertThat(repository.attempt(key)).isEqualTo(AttemptLimitRepository.AttemptResult.LOCKED);
    }

    @Test
    @DisplayName("IP 키는 ipMaxFailures번째까지 허용하고 그 다음부터 잠근다")
    void tryIpAttempt_boundary() {
        for (int i = 1; i <= IP_MAX; i++) {
            assertThat(repository.tryIpAttempt(ip)).as("%d번째", i).isTrue();
        }
        assertThat(repository.tryIpAttempt(ip)).isFalse();
    }

    @Test
    @DisplayName("한 IP가 잠겨도 다른 IP와 같은 회원 키 단위는 영향이 없다")
    void ipLock_doesNotAffectOtherIp() {
        String other = "test-ip-" + UUID.randomUUID();
        String userKeyA = AttemptLimitRepository.key(987654321L, "alice", ip);
        String userKeyB = AttemptLimitRepository.key(987654321L, "alice", other);
        try {
            for (int i = 0; i <= IP_MAX; i++) repository.tryIpAttempt(ip);
            for (int i = 0; i <= MAX; i++) repository.tryAttempt(userKeyA);

            assertThat(repository.tryIpAttempt(ip)).isFalse();
            assertThat(repository.tryAttempt(userKeyA)).isFalse();
            assertThat(repository.tryIpAttempt(other)).isTrue();
            assertThat(repository.tryAttempt(userKeyB)).isTrue();
        } finally {
            template.delete(java.util.List.of(userKeyA, userKeyB, AttemptLimitRepository.ipKey(other)));
        }
    }

    @Test
    @DisplayName("undoIpAttempt는 IP 시도를 1 되돌려 성공 로그인이 한도를 소모하지 않게 한다")
    void undoIpAttempt_decrements() {
        for (int i = 0; i < IP_MAX; i++) repository.tryIpAttempt(ip);

        repository.undoIpAttempt(ip);

        assertThat(template.opsForValue().get(AttemptLimitRepository.ipKey(ip))).isEqualTo(String.valueOf(IP_MAX - 1));
        assertThat(repository.tryIpAttempt(ip)).isTrue();
    }

    @Test
    @DisplayName("undoIpAttempt는 키가 없을 때 -1 키를 새로 만들지 않는다")
    void undoIpAttempt_missingKey_createsNothing() {
        repository.undoIpAttempt(ip);

        assertThat(template.hasKey(AttemptLimitRepository.ipKey(ip))).isFalse();
    }

    @Test
    @DisplayName("IP 키는 고정 창이라 이후 시도가 TTL을 다시 걸지 않고, 회원 키는 시도마다 다시 건다")
    void ipKey_fixedWindow_userKey_sliding() {
        String ipKey = AttemptLimitRepository.ipKey(ip);
        repository.tryIpAttempt(ip);
        assertThat(template.getExpire(ipKey, TimeUnit.SECONDS)).isBetween(890L, 900L);
        template.expire(ipKey, Duration.ofSeconds(100));

        repository.tryIpAttempt(ip);

        assertThat(template.getExpire(ipKey, TimeUnit.SECONDS)).isBetween(1L, 100L);

        repository.tryAttempt(key);
        template.expire(key, Duration.ofSeconds(100));
        repository.tryAttempt(key);
        assertThat(template.getExpire(key, TimeUnit.SECONDS)).isGreaterThan(800L);
    }

    @Test
    @DisplayName("TTL이 없는 IP 키(비정상 상태)에는 TTL을 건다")
    void ipKey_setsTtlOnPersistentKey() {
        String ipKey = AttemptLimitRepository.ipKey(ip);
        template.opsForValue().set(ipKey, "1");

        repository.tryIpAttempt(ip);

        assertThat(template.getExpire(ipKey, TimeUnit.SECONDS)).isBetween(1L, 900L);
    }

    @Test
    @DisplayName("IP 한도를 넘은 뒤 undoIpAttempt를 해도 한도 안으로 돌아가는 건 한 시도분뿐이다")
    void undoIpAttempt_oneAttemptOnly() {
        for (int i = 0; i <= IP_MAX; i++) repository.tryIpAttempt(ip);   // 한도 초과(count = IP_MAX + 1)
        assertThat(repository.tryIpAttempt(ip)).isFalse();               // count = IP_MAX + 2

        repository.undoIpAttempt(ip);                                    // count = IP_MAX + 1

        assertThat(repository.tryIpAttempt(ip)).isFalse();
    }
}
