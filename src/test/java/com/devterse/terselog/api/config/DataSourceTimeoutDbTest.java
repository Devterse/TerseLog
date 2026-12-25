package com.devterse.terselog.api.config;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DB 연결의 socketTimeout·락 대기 설정이 실제 MariaDB 연결에 적용되는지 확인한다(공유 DB, 데이터는 @AfterEach에서 지운다). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class DataSourceTimeoutDbTest {

    private static final int SOCKET_TIMEOUT_MS = 10_000;
    private static final int LOCK_WAIT_SEC = 5;

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired PostRepository postRepository;
    @Autowired DataSource dataSource;

    Long userId;
    Long boardId;
    Long postId;

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            String u = UUID.randomUUID().toString().substring(0, 8);
            User user = User.builder().username("t" + u).email(u + "@t.com").nickname("t" + u).password("pw").roles(Set.of(Role.USER)).build();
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
        tx.executeWithoutResult(s -> {
            query.delete(post).where(post.id.eq(postId)).execute();
            query.delete(board).where(board.id.eq(boardId)).execute();
            query.delete(user).where(user.id.eq(userId)).execute();
        });
    }

    @Test
    @DisplayName("풀의 연결에 socketTimeout(networkTimeout)이 설정값으로 적용된다")
    void connectionHasSocketTimeout() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            assertThat(c.getNetworkTimeout()).isEqualTo(SOCKET_TIMEOUT_MS);
        }
    }

    @Test
    @DisplayName("풀의 연결 세션에 innodb_lock_wait_timeout이 5초로 적용된다")
    void connectionHasLockWaitTimeout() throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT @@SESSION.innodb_lock_wait_timeout")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isEqualTo(LOCK_WAIT_SEC);
        }
    }

    @Test
    @DisplayName("다른 트랜잭션이 행 락을 쥐면 FOR UPDATE는 socketTimeout보다 먼저 락 실패 예외로 끝난다")
    void lockWaitFailsBeforeSocketTimeout() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(s -> {
                assertThat(postRepository.findByIdForUpdate(postId)).isPresent();

                Future<Long> waiter = pool.submit(() -> {
                    long start = System.nanoTime();
                    try {
                        tx.executeWithoutResult(s2 -> postRepository.findByIdForUpdate(postId));
                    } catch (RuntimeException e) {
                        if (!(e instanceof PessimisticLockingFailureException)) {
                            throw e;
                        }
                    }
                    return (System.nanoTime() - start) / 1_000_000;
                });
                try {
                    long elapsedMs = waiter.get();
                    assertThat(elapsedMs).as("락 대기는 5초 근처에서 끝난다").isGreaterThanOrEqualTo(LOCK_WAIT_SEC * 1000L - 500)
                            .isLessThan(SOCKET_TIMEOUT_MS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("락 대기 실패는 PessimisticLockingFailureException(409 1003 경로)으로 변환된다")
    void lockWaitIsTranslated() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(s -> {
                postRepository.findByIdForUpdate(postId);
                Future<?> waiter = pool.submit(() -> tx.executeWithoutResult(s2 -> postRepository.findByIdForUpdate(postId)));
                assertThatThrownBy(waiter::get).hasRootCauseInstanceOf(Exception.class)
                        .cause().isInstanceOf(PessimisticLockingFailureException.class);
            });
        } finally {
            pool.shutdownNow();
        }
    }
}
