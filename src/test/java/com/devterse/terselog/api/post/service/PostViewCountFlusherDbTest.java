package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.RedisTestSupport;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Redis에 쌓은 조회수가 실제 MariaDB view_cnt에 반영되는지 확인한다.
 * 스케줄러가 없는 슬라이스에서 Flusher를 직접 만들고, Redis는 테스트 전용 DB 인덱스(15)를 써서
 * 앱·성능 측정 데이터(DB 0)의 post:view:* 키를 꺼내거나 지우지 않는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostViewCountFlusherDbTest {

    static final int TEST_DATABASE = 15;

    static JedisConnectionFactory factory;
    static StringRedisTemplate template;

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired PostRepository postRepository;
    @Autowired PlatformTransactionManager transactionManager;

    PostViewRepository viewRepository;
    PostViewCountFlusher flusher;
    Long boardId;
    Long userId;
    Long postId;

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

    static void clean() {
        Set<String> keys = template.keys("post:view:*");
        if (keys != null && !keys.isEmpty()) {
            template.delete(keys);
        }
    }

    @BeforeEach
    void setUp() {
        clean();
        viewRepository = new PostViewRepository(template, Duration.ofHours(1));
        flusher = new PostViewCountFlusher(viewRepository, postRepository, transactionManager, 100);
        tx.executeWithoutResult(s -> {
            String u = UUID.randomUUID().toString().substring(0, 8);
            User user = User.builder().username("f" + u).email(u + "@f.com").nickname("f" + u).password("pw").roles(Set.of(Role.USER)).build();
            em.persist(user);
            Board board = Board.builder().name("b").description("d").build();
            em.persist(board);
            Post post = Post.builder().title("t").content("c").board(board).user(user).build();
            em.persist(post);
            userId = user.getId();
            boardId = board.getId();
            postId = post.getId();
        });
    }

    @AfterEach
    void tearDown() {
        clean();
        tx.executeWithoutResult(s -> {
            query.delete(post).where(post.id.eq(postId)).execute();
            query.delete(board).where(board.id.eq(boardId)).execute();
            query.delete(user).where(user.id.eq(userId)).execute();
        });
    }

    private int viewCnt() {
        return tx.execute(s -> {
            em.clear();
            return em.find(Post.class, postId).getViewCnt();
        });
    }

    @Test
    @DisplayName("N번 쌓고 flush하면 view_cnt가 N만큼 늘고 Redis 증가분은 사라진다")
    void flush_addsPendingToViewCnt() {
        for (int i = 0; i < 7; i++) {
            viewRepository.recordView(postId, "ip:10.0.0." + i);
        }
        viewRepository.recordView(postId, "ip:10.0.0.0");   // 중복 조회는 세지 않는다

        int flushed = flusher.flush();

        assertThat(flushed).isEqualTo(1);
        assertThat(viewCnt()).isEqualTo(7);
        assertThat(template.hasKey("post:view:pending:" + postId)).isFalse();
        assertThat(template.opsForSet().members("post:view:dirty")).isEmpty();
    }

    @Test
    @DisplayName("flush를 반복하면 새로 쌓인 증가분만 더해진다")
    void flush_twice() {
        viewRepository.recordView(postId, "ip:1.1.1.1");
        viewRepository.recordView(postId, "ip:2.2.2.2");
        flusher.flush();
        viewRepository.recordView(postId, "ip:3.3.3.3");

        flusher.flush();
        flusher.flush();   // 쌓인 게 없으면 그대로

        assertThat(viewCnt()).isEqualTo(3);
    }

    @Test
    @DisplayName("삭제된 글의 증가분은 예외 없이 버려지고 다른 글 반영에 영향이 없다")
    void flush_deletedPostDiscarded() {
        long deletedId = postId + 1_000_000L;   // 존재하지 않는 id
        viewRepository.recordView(deletedId, "ip:1.1.1.1");
        viewRepository.recordView(postId, "ip:1.1.1.1");

        flusher.flush();

        assertThat(viewCnt()).isEqualTo(1);
        assertThat(template.opsForSet().members("post:view:dirty")).isEmpty();
        assertThat(template.hasKey("post:view:pending:" + deletedId)).isFalse();
    }
}
