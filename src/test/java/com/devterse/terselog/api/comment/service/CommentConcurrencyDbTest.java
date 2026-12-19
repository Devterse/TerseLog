package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.constants.CommentCode;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.exception.CommentException;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 부모 댓글 삭제 ↔ 대댓글 등록·삭제가 엇갈려도 게시글 행 락 순서 덕분에 데드락·FK 오류 없이
 * 댓글 수가 맞는지 실제 MariaDB로 확인한다. 요청마다 별도 트랜잭션이 필요하므로 테스트 트랜잭션을 끄고
 * 만든 데이터는 @AfterEach에서 지운다. 로컬 MariaDB가 필요하다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, CommentServiceImpl.class})
class CommentConcurrencyDbTest {

    static final int ROUNDS = 30;

    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired CommentService commentService;
    @MockitoBean CommentCreateRateLimiter commentCreateRateLimiter;

    Long boardId;
    Long postId;
    Long userId;

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            String u = UUID.randomUUID().toString().substring(0, 8);
            User user = User.builder().username("c" + u).email(u + "@c.com").nickname("c" + u).password("pw").roles(Set.of(Role.USER)).build();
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
        SecurityContextHolder.clearContext();
        tx.executeWithoutResult(s -> {
            em.createQuery("delete from Comment c where c.post.id = :id and c.parent is not null").setParameter("id", postId).executeUpdate();
            em.createQuery("delete from Comment c where c.post.id = :id").setParameter("id", postId).executeUpdate();
            em.createQuery("delete from Post p where p.id = :id").setParameter("id", postId).executeUpdate();
            em.createQuery("delete from Board b where b.id = :id").setParameter("id", boardId).executeUpdate();
            em.remove(em.find(User.class, userId));
        });
    }

    private Long persistComment(Long parentId, boolean softDeleted) {
        return tx.execute(s -> {
            Comment parent = parentId == null ? null : em.getReference(Comment.class, parentId);
            Comment c = Comment.builder().post(em.getReference(Post.class, postId)).parent(parent)
                    .content("내용입니다 열글자 이상").user(em.getReference(User.class, userId)).build();
            if (softDeleted) {
                c.softDelete();
            }
            em.persist(c);
            return c.getId();
        });
    }

    private void setCommentCnt(int cnt) {
        tx.executeWithoutResult(s -> em.createQuery("update Post p set p.commentCnt = :n where p.id = :id")
                .setParameter("n", cnt).setParameter("id", postId).executeUpdate());
    }

    private int commentCnt() {
        return tx.execute(s -> em.createQuery("select p.commentCnt from Post p where p.id = :id", Integer.class)
                .setParameter("id", postId).getSingleResult());
    }

    private long liveComments() {
        return tx.execute(s -> em.createQuery("select count(c) from Comment c where c.post.id = :id and c.deleted = false", Long.class)
                .setParameter("id", postId).getSingleResult());
    }

    private boolean exists(Long commentId) {
        return tx.execute(s -> em.createQuery("select count(c) from Comment c where c.id = :id", Long.class)
                .setParameter("id", commentId).getSingleResult()) > 0;
    }

    private boolean isDeleted(Long commentId) {
        return tx.execute(s -> em.createQuery("select c.deleted from Comment c where c.id = :id", Boolean.class)
                .setParameter("id", commentId).getSingleResult());
    }

    /** 작업들을 각자 스레드에서 동시에 시작시키고, 작업이 던진 예외를 그대로(null이면 성공) 돌려준다. */
    private List<Throwable> runConcurrently(List<Runnable> actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.size());
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();
        for (Runnable action : actions) {
            Callable<Throwable> task = () -> {
                TestAuth.login(userId, Role.ADMIN);   // SecurityContext는 스레드마다 따로다
                ready.countDown();
                start.await();
                try {
                    action.run();
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            futures.add(pool.submit(task));
        }
        ready.await();
        start.countDown();
        List<Throwable> results = new ArrayList<>();
        for (Future<Throwable> f : futures) {
            results.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return results;
    }

    @Test
    @DisplayName("삭제 표시된 부모의 마지막 대댓글 둘을 동시에 지우면 둘 다 성공하고 부모도 지워져 댓글 수가 0이다")
    void deleteLastTwoReplies_concurrently_removesParent() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            // given: 삭제 표시된 부모 + 대댓글 2개(삭제되지 않은 댓글 2개)
            Long parentId = persistComment(null, true);
            Long r1 = persistComment(parentId, false);
            Long r2 = persistComment(parentId, false);
            setCommentCnt(2);

            // when
            List<Throwable> errors = runConcurrently(List.of(
                    () -> commentService.delete(postId, r1),
                    () -> commentService.delete(postId, r2)));

            // then
            assertThat(errors).as("round %d 오류", round).containsOnlyNulls();
            assertThat(exists(r1)).isFalse();
            assertThat(exists(r2)).isFalse();
            assertThat(exists(parentId)).as("round %d 부모 행이 남음", round).isFalse();
            assertThat(commentCnt()).isZero();
        }
    }

    @Test
    @DisplayName("대댓글 없는 부모 삭제와 그 부모에 대한 대댓글 등록이 동시에 와도 데드락·FK 오류 없이 한쪽 결과로 정리되고 댓글 수가 맞는다")
    void deleteParent_concurrentlyWithReplyCreate_consistent() throws Exception {
        int replySucceeded = 0;
        int parentHardDeleted = 0;
        for (int round = 0; round < ROUNDS; round++) {
            // given: 대댓글 없는 부모(삭제되지 않은 댓글 1개)
            Long parentId = persistComment(null, false);
            setCommentCnt(1);

            // when
            List<Throwable> errors = runConcurrently(List.of(
                    () -> commentService.delete(postId, parentId),
                    () -> commentService.addComment(postId, CommentCreate.builder().content("대댓글입니다 열글자 이상").parentId(parentId).build())));

            // then: 삭제는 항상 성공, 등록은 성공 또는 부모가 이미 지워져 c003
            assertThat(errors.get(0)).as("round %d 부모 삭제", round).isNull();
            Throwable createError = errors.get(1);
            if (createError == null) {
                replySucceeded++;
                assertThat(exists(parentId)).isTrue();
                assertThat(isDeleted(parentId)).as("대댓글이 달린 부모는 삭제 표시만").isTrue();
            } else {
                parentHardDeleted++;
                assertThat(createError).as("round %d 등록 오류", round).isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
                assertThat(exists(parentId)).isFalse();
            }
            assertThat(commentCnt()).as("round %d 댓글 수", round).isEqualTo((int) liveComments());

            // 다음 라운드를 위한 정리
            tx.executeWithoutResult(s -> {
                em.createQuery("delete from Comment c where c.post.id = :id and c.parent is not null").setParameter("id", postId).executeUpdate();
                em.createQuery("delete from Comment c where c.post.id = :id").setParameter("id", postId).executeUpdate();
            });
        }
        assertThat(replySucceeded + parentHardDeleted).isEqualTo(ROUNDS);
    }
}
