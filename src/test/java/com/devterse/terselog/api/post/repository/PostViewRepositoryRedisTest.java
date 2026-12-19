package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.repository.PostViewRepository.PendingViewCount;
import com.devterse.terselog.support.RedisTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 조회수 버퍼 Lua(recordView·drainPending·restorePending)를 실제 Redis로 확인한다.
 * 앱·성능 측정 데이터(DB 0)의 post:view:* 키와 공용 dirty Set을 건드리지 않도록 테스트 전용 Redis DB 인덱스를 쓴다.
 */
class PostViewRepositoryRedisTest {

    /** 앱은 DB 0을 쓴다. 이 테스트는 DB 15의 post:view:* 키만 지운다 */
    static final int TEST_DATABASE = 15;
    static final Duration TTL = Duration.ofHours(1);
    static final long BASE = 900_000_000_000L;

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;
    PostViewRepository repository;

    @BeforeAll
    static void connect() {
        factory = RedisTestSupport.connectOrSkip(TEST_DATABASE);
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    @AfterAll
    static void close() {
        if (template != null) {
            clean();
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    @BeforeEach
    void setUp() {
        clean();
        repository = new PostViewRepository(template, TTL);
    }

    static void clean() {
        Set<String> keys = template.keys("post:view:*");
        if (keys != null && !keys.isEmpty()) {
            template.delete(keys);
        }
    }

    private String pending(long postId) {
        return template.opsForValue().get("post:view:pending:" + postId);
    }

    private Set<String> dirty() {
        return template.opsForSet().members("post:view:dirty");
    }

    @Test
    @DisplayName("첫 조회는 증가분(INCR)과 dirty 등록을 함께 하고 이번 조회를 포함한 증가분을 반환한다")
    void recordView_first() {
        long postId = BASE + 1;

        long result = repository.recordView(postId, "ip:1.2.3.4");

        assertThat(result).isEqualTo(1);
        assertThat(pending(postId)).isEqualTo("1");
        assertThat(dirty()).containsExactly(String.valueOf(postId));
        Long ttlMs = template.getExpire("post:view:" + postId + ":ip:1.2.3.4", TimeUnit.MILLISECONDS);
        assertThat(ttlMs).isBetween(1L, TTL.toMillis());
        assertThat(template.hasKey("post:view:pending:" + postId)).isTrue();
        assertThat(template.getExpire("post:view:pending:" + postId)).isEqualTo(-1L);   // 증가분은 TTL 없음
    }

    @Test
    @DisplayName("TTL 안의 중복 조회는 증가 없이 현재 증가분을 반환하고, 다른 조회자는 증가시킨다")
    void recordView_repeat() {
        long postId = BASE + 2;

        long first = repository.recordView(postId, "ip:1.2.3.4");
        long repeat = repository.recordView(postId, "ip:1.2.3.4");
        long other = repository.recordView(postId, "user:7");
        long repeatAgain = repository.recordView(postId, "ip:1.2.3.4");

        assertThat(first).isEqualTo(1);
        assertThat(repeat).isEqualTo(1);
        assertThat(other).isEqualTo(2);
        assertThat(repeatAgain).isEqualTo(2);
        assertThat(pending(postId)).isEqualTo("2");
    }

    @Test
    @DisplayName("증가분이 없는 글의 중복 조회(꺼낸 뒤)는 0을 반환한다")
    void recordView_repeatAfterDrain_returnsZero() {
        long postId = BASE + 3;
        repository.recordView(postId, "ip:1.2.3.4");
        repository.drainPending(10);

        long repeat = repository.recordView(postId, "ip:1.2.3.4");

        assertThat(repeat).isZero();
        assertThat(pending(postId)).isNull();
        assertThat(dirty()).isEmpty();
    }

    @Test
    @DisplayName("조회 기록 TTL이 지나면 같은 조회자도 다시 센다")
    void recordView_afterTtl() throws Exception {
        PostViewRepository shortTtl = new PostViewRepository(template, Duration.ofMillis(300));
        long postId = BASE + 4;

        shortTtl.recordView(postId, "ip:1.2.3.4");
        Thread.sleep(500);
        long again = shortTtl.recordView(postId, "ip:1.2.3.4");

        assertThat(again).isEqualTo(2);
    }

    @Test
    @DisplayName("drainPending은 증가분을 꺼내고 증가분 키와 dirty 등록을 지운다")
    void drainPending_clears() {
        long a = BASE + 10;
        long b = BASE + 11;
        repository.recordView(a, "ip:1.1.1.1");
        repository.recordView(a, "ip:2.2.2.2");
        repository.recordView(b, "ip:1.1.1.1");

        List<PendingViewCount> drained = repository.drainPending(10);

        assertThat(drained).containsExactlyInAnyOrder(new PendingViewCount(a, 2), new PendingViewCount(b, 1));
        assertThat(pending(a)).isNull();
        assertThat(pending(b)).isNull();
        assertThat(dirty()).isEmpty();
        assertThat(repository.drainPending(10)).isEmpty();
    }

    @Test
    @DisplayName("drainPending은 limit개까지만 꺼내고 나머지는 dirty에 남긴다")
    void drainPending_limit() {
        for (int i = 0; i < 5; i++) {
            repository.recordView(BASE + 20 + i, "ip:1.1.1.1");
        }

        List<PendingViewCount> drained = repository.drainPending(2);

        assertThat(drained).hasSize(2);
        assertThat(dirty()).hasSize(3);
        for (PendingViewCount count : drained) {
            assertThat(pending(count.postId())).isNull();
        }
    }

    @Test
    @DisplayName("꺼낸 뒤 새 조회는 1부터 다시 쌓이고 dirty에 다시 들어간다")
    void recordView_afterDrain_restartsFromOne() {
        long postId = BASE + 30;
        repository.recordView(postId, "ip:1.1.1.1");
        repository.drainPending(10);

        long result = repository.recordView(postId, "ip:2.2.2.2");

        assertThat(result).isEqualTo(1);
        assertThat(dirty()).containsExactly(String.valueOf(postId));
    }

    @Test
    @DisplayName("restorePending은 기존 증가분에 더하고 dirty에 넣는다")
    void restorePending_addsAndMarksDirty() {
        long existing = BASE + 40;
        long gone = BASE + 41;
        repository.recordView(existing, "ip:1.1.1.1");
        repository.recordView(existing, "ip:2.2.2.2");
        repository.recordView(existing, "ip:3.3.3.3");   // 3

        repository.restorePending(List.of(new PendingViewCount(existing, 4), new PendingViewCount(gone, 5)));

        assertThat(pending(existing)).isEqualTo("7");
        assertThat(pending(gone)).isEqualTo("5");
        assertThat(dirty()).containsExactlyInAnyOrder(String.valueOf(existing), String.valueOf(gone));
        assertThat(repository.drainPending(10))
                .containsExactlyInAnyOrder(new PendingViewCount(existing, 7), new PendingViewCount(gone, 5));
    }

    @Test
    @DisplayName("restorePending에 빈 목록을 주면 아무것도 하지 않는다")
    void restorePending_empty() {
        repository.restorePending(List.of());

        assertThat(dirty()).isEmpty();
    }

    @Test
    @DisplayName("동시 조회 중 drain을 반복해도 꺼낸 합 + 남은 값 = 조회 수(유실·중복 없음)")
    void drainWhileRecording_noLossNoDuplicate() throws Exception {
        int threads = 8;
        int viewsPerThread = 300;
        long[] postIds = {BASE + 50, BASE + 51, BASE + 52};
        ExecutorService pool = Executors.newFixedThreadPool(threads + 1);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean recording = new AtomicBoolean(true);
        Map<Long, Long> drainedSum = new HashMap<>();

        List<Future<?>> writers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int threadNo = t;
            writers.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < viewsPerThread; i++) {
                    // 조회자 키가 모두 달라 매 조회가 센다
                    repository.recordView(postIds[i % postIds.length], "ip:t" + threadNo + "-" + i);
                }
                return null;
            }));
        }
        Future<?> drainer = pool.submit(() -> {
            start.await();
            while (recording.get()) {
                repository.drainPending(2).forEach(c -> drainedSum.merge(c.postId(), c.delta(), Long::sum));
            }
            return null;
        });

        start.countDown();
        for (Future<?> writer : writers) {
            writer.get(60, TimeUnit.SECONDS);
        }
        recording.set(false);
        drainer.get(60, TimeUnit.SECONDS);
        pool.shutdown();
        repository.drainPending(100).forEach(c -> drainedSum.merge(c.postId(), c.delta(), Long::sum));

        long total = drainedSum.values().stream().mapToLong(Long::longValue).sum();
        assertThat(total).isEqualTo((long) threads * viewsPerThread);
        assertThat(dirty()).isEmpty();
        for (long postId : postIds) {
            assertThat(pending(postId)).isNull();
        }
    }

    @Test
    @DisplayName("여러 스레드가 동시에 drain해도 꺼낸 합 = 쌓인 합이고 한 글은 한 번만 꺼내진다")
    void concurrentDrain_noDuplicate() throws Exception {
        int posts = 200;
        long expected = 0;
        for (int p = 0; p < posts; p++) {
            for (int v = 0; v <= p % 3; v++) {
                repository.recordView(BASE + 1000 + p, "ip:v" + v);
                expected++;
            }
        }
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<PendingViewCount>>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Callable<List<PendingViewCount>> task = () -> {
                start.await();
                List<PendingViewCount> mine = new ArrayList<>();
                List<PendingViewCount> batch;
                do {
                    batch = repository.drainPending(7);
                    mine.addAll(batch);
                } while (!batch.isEmpty());
                return mine;
            };
            futures.add(pool.submit(task));
        }
        start.countDown();
        List<PendingViewCount> all = new ArrayList<>();
        for (Future<List<PendingViewCount>> future : futures) {
            all.addAll(future.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(all.stream().mapToLong(PendingViewCount::delta).sum()).isEqualTo(expected);
        assertThat(all.stream().map(PendingViewCount::postId).distinct().count()).isEqualTo(posts);
        assertThat(all).hasSize(posts);
        assertThat(dirty()).isEmpty();
    }
}
