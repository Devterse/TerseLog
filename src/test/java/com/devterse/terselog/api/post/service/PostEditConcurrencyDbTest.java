package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.comment.service.CommentCreateRateLimiter;
import com.devterse.terselog.api.comment.service.CommentPostDeletionListener;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.comment.service.CommentServiceImpl;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.request.PostEdit;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.comment.entity.QComment.comment;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.post.entity.QPostLike.postLike;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 수정이 동시 카운터 갱신(좋아요·조회)·소프트 삭제를 옛 값으로 덮어쓰지 않는지 실제 MariaDB로 확인한다.
 * 요청마다 별도 트랜잭션이 필요하므로 테스트 트랜잭션을 끄고 만든 데이터는 @AfterEach에서 지운다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, PostServiceImpl.class, CommentPostDeletionListener.class, CommentServiceImpl.class})
class PostEditConcurrencyDbTest {

    static final int LIKERS = 8;
    static final int EDITS = 20;
    static final int VIEWS_PER_THREAD = 10;

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired PostService postService;
    @Autowired CommentService commentService;
    @MockitoBean PostViewRepository postViewRepository;   // Redis 없이 실행(조회수 반영은 PostRepository.addViewCount로 직접 한다)
    @Autowired PostRepository postRepository;
    @MockitoBean PostCreateRateLimiter postCreateRateLimiter;
    @MockitoBean CommentCreateRateLimiter commentCreateRateLimiter;


    Long boardId;
    Long postId;
    List<Long> userIds = new ArrayList<>();   // 0번이 작성자

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < LIKERS + 1; i++) {
                String u = UUID.randomUUID().toString().substring(0, 8);
                User user = User.builder().username("e" + u).email(u + "@e.com").nickname("e" + u).password("pw").roles(Set.of(Role.USER)).build();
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

    /** 작업들을 출발 신호에 맞춰 동시에 실행하고 예외를 모아 돌려준다. 각 작업은 [userId, Runnable]. */
    private List<Throwable> runAll(List<Long> asUsers, List<Runnable> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> results = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            Long userId = asUsers.get(i);
            Runnable task = tasks.get(i);
            results.add(pool.submit(() -> {
                TestAuth.login(userId, Role.USER);
                try {
                    start.await();
                    task.run();
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        start.countDown();
        List<Throwable> errors = new ArrayList<>();
        for (Future<Throwable> f : results) {
            Throwable t = f.get(60, TimeUnit.SECONDS);
            if (t != null) errors.add(t);
        }
        pool.shutdown();
        return errors;
    }

    @Test
    @DisplayName("게시글 수정이 좋아요·조회수 반영(addViewCount)과 동시에 실행돼도 모두 성공하고 like_cnt는 좋아요 행 수, view_cnt는 반영한 합과 같다(유실 없음)")
    void editWithLikesAndViewCountFlush() throws Exception {
        // given
        List<Long> users = new ArrayList<>();
        List<Runnable> tasks = new ArrayList<>();
        AtomicInteger views = new AtomicInteger();   // 반영한 증가분의 합
        users.add(userIds.get(0));
        tasks.add(() -> {
            for (int r = 0; r < EDITS; r++) {
                postService.edit(postId, PostEdit.builder().title("t" + r).content("c" + r).boardId(boardId).build());
            }
        });
        for (int i = 1; i <= LIKERS; i++) {
            users.add(userIds.get(i));
            tasks.add(() -> {
                postService.like(postId);
                for (int r = 0; r < VIEWS_PER_THREAD; r++) {
                    int delta = 1 + r % 3;
                    tx.executeWithoutResult(s -> assertThat(postRepository.addViewCount(postId, delta)).isEqualTo(1));
                    views.addAndGet(delta);
                }
            });
        }

        // when
        List<Throwable> errors = runAll(users, tasks);

        // then
        assertThat(errors).isEmpty();
        em.clear();
        Post post = em.find(Post.class, postId);
        long likeRows = query.select(postLike.count()).from(postLike).where(postLike.post.id.eq(postId)).fetchOne();
        assertThat(likeRows).isEqualTo(LIKERS);
        assertThat(post.getLikeCnt()).isEqualTo(LIKERS);
        assertThat(post.getViewCnt()).isEqualTo(views.get());
        assertThat(post.getTitle()).startsWith("t");
    }

    @Test
    @DisplayName("댓글 수정과 소프트 삭제가 동시에 실행돼도 삭제 표시가 유지되고 comment_cnt는 삭제되지 않은 댓글 수와 같다")
    void commentEditWithSoftDelete() throws Exception {
        // given: 작성자(0번)의 부모 댓글 + 다른 회원의 대댓글(부모는 삭제 시 소프트 삭제)
        TestAuth.login(userIds.get(0), Role.USER);
        Long parentId = commentService.addComment(postId, CommentCreate.builder().content("부모 댓글 내용입니다 열글자").build());
        TestAuth.login(userIds.get(1), Role.USER);
        commentService.addComment(postId, CommentCreate.builder().content("대댓글 내용입니다 열글자이상").parentId(parentId).build());
        SecurityContextHolder.clearContext();

        List<Runnable> tasks = List.of(
                () -> {
                    for (int r = 0; r < EDITS; r++) {
                        try {
                            commentService.edit(postId, parentId, CommentEdit.builder().content("수정된 부모 댓글 내용 " + r).build());
                        } catch (com.devterse.terselog.api.comment.exception.CommentException e) {
                            return;   // 삭제 후 수정은 404가 정상
                        }
                    }
                },
                () -> commentService.delete(postId, parentId));

        // when
        List<Throwable> errors = runAll(List.of(userIds.get(0), userIds.get(0)), tasks);

        // then
        assertThat(errors).isEmpty();
        em.clear();
        assertThat(em.find(Comment.class, parentId).isDeleted()).isTrue();
        long live = query.select(comment.count()).from(comment).where(comment.post.id.eq(postId), comment.deleted.isFalse()).fetchOne();
        assertThat(live).isEqualTo(1);
        assertThat(em.find(Post.class, postId).getCommentCnt()).isEqualTo((int) live);
    }
}
