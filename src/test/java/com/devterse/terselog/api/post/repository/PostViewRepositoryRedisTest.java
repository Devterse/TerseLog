package com.devterse.terselog.api.post.repository;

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
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 조회 기록(recordFirstView)을 실제 Redis로 확인한다.
 * 앱·성능 측정 데이터(DB 0)의 post:view:* 키를 건드리지 않도록 테스트 전용 Redis DB 인덱스를 쓴다.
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
        factory = RedisTestSupport.connect(TEST_DATABASE);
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

    @Test
    @DisplayName("첫 조회만 true이고, 같은 조회자의 재조회는 false, 다른 조회자·다른 글은 true다")
    void recordFirstView_oncePerViewerAndPost() {
        long postId = BASE + 1;

        assertThat(repository.recordFirstView(postId, "ip:1.2.3.4")).isTrue();
        assertThat(repository.recordFirstView(postId, "ip:1.2.3.4")).isFalse();
        assertThat(repository.recordFirstView(postId, "user:7")).isTrue();
        assertThat(repository.recordFirstView(postId + 1, "ip:1.2.3.4")).isTrue();
        assertThat(template.getExpire("post:view:" + postId + ":ip:1.2.3.4", TimeUnit.MILLISECONDS))
                .isBetween(1L, TTL.toMillis());
    }

    @Test
    @DisplayName("조회 기록 TTL이 지나면 같은 조회자도 다시 센다")
    void recordFirstView_afterTtl() throws Exception {
        PostViewRepository shortTtl = new PostViewRepository(template, Duration.ofMillis(300));
        long postId = BASE + 4;

        shortTtl.recordFirstView(postId, "ip:1.2.3.4");
        Thread.sleep(500);

        assertThat(shortTtl.recordFirstView(postId, "ip:1.2.3.4")).isTrue();
    }

    @Test
    @DisplayName("같은 조회자가 동시에 조회해도 한 번만 true다")
    void recordFirstView_concurrent_onlyOne() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            results.add(pool.submit(() -> {
                start.await();
                return repository.recordFirstView(BASE + 5, "ip:1.2.3.4");
            }));
        }
        start.countDown();
        int first = 0;
        for (Future<Boolean> result : results) {
            if (result.get(60, TimeUnit.SECONDS)) {
                first++;
            }
        }
        pool.shutdown();

        assertThat(first).isEqualTo(1);
    }
}
