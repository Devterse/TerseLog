package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 게시글 행 락 쿼리 3개가 실제로 배타 락(FOR UPDATE)을 잡는지 확인한다.
 * 락을 잡은 트랜잭션이 열려 있는 동안 다른 연결의 {@code SELECT ... FOR UPDATE NOWAIT}가 실패해야 한다
 * (Hibernate·QueryDSL 변경으로 FOR UPDATE가 빠지면 이 테스트가 잡는다).
 * 로컬 MariaDB(test DB)가 필요하다. 별도 연결이 필요하므로 테스트 트랜잭션을 끄고 데이터는 @AfterEach에서 지운다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostRowLockDbTest {

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired PostRepository postRepository;

    Long userId;
    Long boardId;
    Long postId;

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            String u = UUID.randomUUID().toString().substring(0, 8);
            User user = User.builder().username("l" + u).email(u + "@l.com").nickname("l" + u).password("pw").roles(Set.of(Role.USER)).build();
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

    /** 다른 스레드(다른 연결)의 새 트랜잭션에서 같은 글을 NOWAIT로 잠가 보고, 락 때문에 실패하면 true. */
    private boolean otherConnectionIsBlocked() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            return pool.submit(() -> {
                try {
                    // 네이티브 유지: 검증 대상(QueryDSL setLockMode)과 독립된 고정 SQL로 다른 연결의 행 락을 직접 확인하려고 네이티브로 둔다
                    tx.executeWithoutResult(s -> em.createNativeQuery("select id from tb_post where id = :id for update nowait")
                            .setParameter("id", postId).getResultList());
                    return false;
                } catch (RuntimeException e) {
                    return true;
                }
            }).get();
        } finally {
            pool.shutdown();
        }
    }

    private void assertHoldsLock(Consumer<Long> lockQuery) throws Exception {
        boolean[] blockedWhileHeld = new boolean[1];
        tx.executeWithoutResult(s -> {
            lockQuery.accept(postId);
            try {
                blockedWhileHeld[0] = otherConnectionIsBlocked();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(blockedWhileHeld[0]).as("락을 잡은 동안 다른 연결의 FOR UPDATE NOWAIT는 실패해야 한다").isTrue();
        assertThat(otherConnectionIsBlocked()).as("커밋 후에는 락이 풀려 다른 연결이 잡을 수 있다(대조군)").isFalse();
    }

    @Test
    @DisplayName("락 없는 대조군: 락을 잡지 않으면 다른 연결이 바로 잡는다")
    void controlWithoutLock() throws Exception {
        assertThat(otherConnectionIsBlocked()).isFalse();
    }

    @Test
    @DisplayName("findByIdForUpdate는 게시글 행을 배타 락으로 잡는다")
    void findByIdForUpdateLocks() throws Exception {
        assertHoldsLock(id -> assertThat(postRepository.findByIdForUpdate(id)).isPresent());
    }

    @Test
    @DisplayName("findLikeCountByIdForUpdate는 게시글 행을 배타 락으로 잡는다")
    void findLikeCountByIdForUpdateLocks() throws Exception {
        assertHoldsLock(id -> assertThat(postRepository.findLikeCountByIdForUpdate(id)).contains(0));
    }

    @Test
    @DisplayName("lockById는 게시글 행을 배타 락으로 잡는다")
    void lockByIdLocks() throws Exception {
        assertHoldsLock(id -> assertThat(postRepository.lockById(id)).contains(id));
    }

    @Test
    @DisplayName("없는 글이면 락 쿼리는 모두 empty다")
    void missingPostIsEmpty() {
        tx.executeWithoutResult(s -> {
            assertThat(postRepository.findByIdForUpdate(-1L)).isEmpty();
            assertThat(postRepository.findLikeCountByIdForUpdate(-1L)).isEmpty();
            assertThat(postRepository.lockById(-1L)).isEmpty();
        });
    }
}
