package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.comment.service.CommentCreateRateLimiter;
import com.devterse.terselog.api.comment.service.CommentPostDeletionListener;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.comment.service.CommentServiceImpl;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.comment.entity.QComment.comment;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.post.entity.QPostLike.postLike;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 게시글에 대한 동시 요청(댓글 등록·좋아요)이 데드락 없이 모두 성공하는지 실제 MariaDB로 확인한다.
 * 요청마다 별도 트랜잭션이 필요하므로 테스트 트랜잭션을 끄고(NOT_SUPPORTED) 만든 데이터는 @AfterEach에서 지운다.
 * 로컬 MariaDB(test DB)가 필요하다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, PostServiceImpl.class, CommentPostDeletionListener.class, CommentServiceImpl.class})
class PostConcurrencyDbTest {

    static final int THREADS = 10;
    static final int REQUESTS_PER_THREAD = 3;

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired PostService postService;
    @Autowired CommentService commentService;
    @Autowired PostRepository postRepository;
    @MockitoBean PostViewRepository postViewRepository;   // Redis 없이 실행
    @MockitoBean PostCreateRateLimiter postCreateRateLimiter;
    @MockitoBean CommentCreateRateLimiter commentCreateRateLimiter;


    Long boardId;
    Long postId;
    List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < THREADS; i++) {
                String u = UUID.randomUUID().toString().substring(0, 8);
                User user = User.builder().username("c" + u).email(u + "@c.com").nickname("c" + u).password("pw").roles(Set.of(Role.USER)).build();
                em.persist(user);
                userIds.add(user.getId());
            }
            Board board = Board.builder().name("b").description("d").build();
            em.persist(board);
            Post post = Post.builder().title("t").content("c").board(board).user(em.find(User.class, userIds.get(0))).build();
            em.persist(post);
            boardId = board.getId();
            postId = post.getId();
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        tx.executeWithoutResult(s -> {
            query.delete(comment).where(comment.post.id.eq(postId), comment.parent.isNotNull()).execute();
            query.delete(comment).where(comment.post.id.eq(postId)).execute();
            query.delete(postLike).where(postLike.post.id.eq(postId)).execute();
            query.delete(post).where(post.id.eq(postId)).execute();
            query.delete(board).where(board.id.eq(boardId)).execute();
            for (Long id : userIds) {
                em.remove(em.find(User.class, id));
            }
        });
    }

    /** 회원마다 스레드 하나로, 출발 신호에 맞춰 동시에 요청을 보낸다. 실패한 요청 수를 돌려준다. */
    private long runConcurrently(java.util.function.Consumer<Integer> request) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Long userId = userIds.get(i);
            Callable<Integer> task = () -> {
                TestAuth.login(userId, Role.USER);   // SecurityContext는 스레드마다 따로다
                start.await();
                int failures = 0;
                for (int r = 0; r < REQUESTS_PER_THREAD; r++) {
                    try {
                        request.accept(r);
                    } catch (RuntimeException e) {
                        failures++;
                    }
                }
                SecurityContextHolder.clearContext();
                return failures;
            };
            results.add(pool.submit(task));
        }
        start.countDown();
        long failures = 0;
        for (Future<Integer> f : results) {
            failures += f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        return failures;
    }

    private Post reloadPost() {
        em.clear();
        return em.find(Post.class, postId);
    }

    @Test
    @DisplayName("같은 글에 댓글이 동시에 달려도 데드락 없이 모두 저장되고 댓글 수가 맞는다")
    void concurrentComments_allSucceed() throws Exception {
        // when
        long failures = runConcurrently(r ->
                commentService.addComment(postId, CommentCreate.builder().content("동시에 다는 댓글입니다 " + r).build()));

        // then
        assertThat(failures).isZero();
        long rows = query.select(comment.count()).from(comment).where(comment.post.id.eq(postId)).fetchOne();
        assertThat(rows).isEqualTo(THREADS * REQUESTS_PER_THREAD);
        assertThat(reloadPost().getCommentCnt()).isEqualTo(THREADS * REQUESTS_PER_THREAD);
    }

    @Test
    @DisplayName("같은 글에 좋아요·취소가 동시에 몰려도 데드락 없이 모두 성공하고 좋아요 수가 실제 행 수와 같다")
    void concurrentLikes_allSucceed() throws Exception {
        // when: 회원마다 좋아요 → 취소 → 좋아요
        long failures = runConcurrently(r -> {
            if (r % 2 == 0) {
                postService.like(postId);
            } else {
                postService.unlike(postId);
            }
        });

        // then
        assertThat(failures).isZero();
        long rows = query.select(postLike.count()).from(postLike).where(postLike.post.id.eq(postId)).fetchOne();
        assertThat(rows).isEqualTo(THREADS);
        assertThat(reloadPost().getLikeCnt()).isEqualTo(THREADS);
    }

    @Test
    @DisplayName("서로 다른 회원이 동시에 좋아요하면 응답 좋아요 수가 1부터 N까지 겹치지 않고 최종 like_cnt와 같다")
    void concurrentLikes_responseCountsAreSequential() throws Exception {
        // given
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PostLikeResponse>> results = new ArrayList<>();
        for (Long userId : userIds) {
            results.add(pool.submit(() -> {
                TestAuth.login(userId, Role.USER);
                start.await();
                try {
                    return postService.like(postId);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }

        // when
        start.countDown();
        List<Integer> counts = new ArrayList<>();
        for (Future<PostLikeResponse> f : results) {
            counts.add(f.get(60, TimeUnit.SECONDS).getLikeCnt());
        }
        pool.shutdown();

        // then: 행 락으로 직렬화되므로 응답이 겹치거나 빠지지 않는다
        assertThat(counts).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        assertThat(reloadPost().getLikeCnt()).isEqualTo(THREADS);
    }

    @Test
    @DisplayName("findLikeCountByIdForUpdate는 실제 like_cnt를 읽고 없는 글이면 empty다")
    void findLikeCountByIdForUpdate_readsValue() {
        // given
        tx.executeWithoutResult(s -> postRepository.incrementLikeCount(postId));

        // when, then
        tx.executeWithoutResult(s -> {
            assertThat(postRepository.findLikeCountByIdForUpdate(postId)).contains(1);
            assertThat(postRepository.findLikeCountByIdForUpdate(-1L)).isEmpty();
        });
    }

    @Test
    @DisplayName("lockById는 있으면 id를 돌려주고 없는 글이면 empty다")
    void lockById_readsId() {
        tx.executeWithoutResult(s -> {
            assertThat(postRepository.lockById(postId)).contains(postId);
            assertThat(postRepository.lockById(-1L)).isEmpty();
        });
    }

    @Test
    @DisplayName("findLikeCountByIdForUpdate와 lockById는 다른 트랜잭션의 같은 글 락을 커밋까지 기다린다")
    void lockQueries_blockOtherTransaction() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int variant = 0; variant < 2; variant++) {
                CountDownLatch locked = new CountDownLatch(1);
                CountDownLatch release = new CountDownLatch(1);
                int v = variant;
                // 락을 잡고 대기하는 트랜잭션
                Future<?> holder = pool.submit(() -> tx.executeWithoutResult(s -> {
                    if (v == 0) {
                        postRepository.findLikeCountByIdForUpdate(postId);
                    } else {
                        postRepository.lockById(postId);
                    }
                    locked.countDown();
                    try {
                        release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

                // 같은 락을 요청하는 다른 트랜잭션은 해제 전까지 끝나지 않는다
                Future<?> waiter = pool.submit(() -> tx.executeWithoutResult(s -> postRepository.lockById(postId)));
                try {
                    waiter.get(1, TimeUnit.SECONDS);
                    org.junit.jupiter.api.Assertions.fail("락이 걸려 있는데 다른 트랜잭션이 바로 끝났다");
                } catch (TimeoutException expected) {
                    // 기다리는 것이 정상
                }
                release.countDown();
                waiter.get(30, TimeUnit.SECONDS);
                holder.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
