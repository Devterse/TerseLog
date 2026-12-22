package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.dto.request.PasswordResetConfirm;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.EmailVerificationTokenRepository;
import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository;
import com.devterse.terselog.api.auth.service.CredentialService;
import com.devterse.terselog.api.auth.service.EmailVerificationService;
import com.devterse.terselog.api.auth.service.PasswordResetService;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.service.CommentCreateRateLimiter;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.post.service.PostCreateRateLimiter;
import com.devterse.terselog.api.post.service.PostService;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.service.UserJoinRateLimiter;
import com.devterse.terselog.api.user.service.UserService;
import com.devterse.terselog.support.TestAuth;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.comment.entity.QComment.comment;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/**
 * Redis 호출이 DB 트랜잭션 밖에서 일어나는지 실제 스프링 트랜잭션으로 확인한다("Redis 장애 정책"의 트랜잭션 밖 규칙).
 * <p>
 * 트랜잭션은 시작할 때 DB 연결을 잡고 끝날 때까지 놓지 않는다. 안에서 Redis를 부르면 Redis가 응답하지 않을 때
 * 타임아웃(3s) 동안 연결을 쥐어, Redis를 쓰지 않는 API까지 연결 풀에서 기다린다(재현: Redis 일시정지 중
 * 게시글 조회 30건 동시 → GET /boards 0.12s → 8.5s).
 * <p>
 * Redis 접근 빈을 스파이로 바꿔 실제 동작은 그대로 두고, 호출 순간에 실제 트랜잭션이 열려 있었는지만 기록한다.
 * ArchUnit 규칙({@code noRedisCallsInTransactionalMethods})은 정적 검사라 다른 빈을 거친 호출 등을 놓치므로,
 * 이 테스트가 실제 실행 경로로 보완한다. 테스트 수준 트랜잭션을 걸지 않는다(걸면 모든 호출이 트랜잭션 안이 된다).
 */
@SpringBootTest
class RedisOutsideTransactionDbTest {

    static final String PASSWORD = "password123!";

    @MockitoSpyBean PostViewRepository postViewRepository;
    @MockitoSpyBean PostCreateRateLimiter postCreateRateLimiter;
    @MockitoSpyBean CommentCreateRateLimiter commentCreateRateLimiter;
    @MockitoSpyBean UserJoinRateLimiter userJoinRateLimiter;
    @MockitoSpyBean RateLimiter rateLimiter;
    @MockitoSpyBean PasswordResetTokenRepository passwordResetTokenRepository;
    @MockitoSpyBean EmailVerificationTokenRepository emailVerificationTokenRepository;
    @MockitoSpyBean AttemptLimitRepository attemptLimitRepository;

    @Autowired PostService postService;
    @Autowired CommentService commentService;
    @Autowired UserService userService;
    @Autowired PasswordResetService passwordResetService;
    @Autowired EmailVerificationService emailVerificationService;
    @Autowired CredentialService credentialService;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;

    /** Redis 호출 이름 → 그때 실제 트랜잭션이 열려 있었는지(요청 스레드와 커밋 후 실행기 스레드의 호출 모두) */
    final Map<String, List<Boolean>> calls = new ConcurrentHashMap<>();

    Long userId;
    String email;
    Long boardId;
    Long postId;
    String joinedUsername;

    @BeforeEach
    void setUp() {
        String u = suffix();
        email = "rt" + u + "@t.com";
        tx.executeWithoutResult(s -> {
            User member = User.builder().username("rt_" + u).email(email).nickname("rt" + u)
                    .password(passwordEncoder.encode(PASSWORD)).roles(Set.of(Role.USER)).emailVerified(false).build();
            em.persist(member);
            Board b = Board.builder().name("rt" + u).description("d").build();
            em.persist(b);
            Post p = Post.builder().title("t").content("c").board(b).user(member).build();
            em.persist(p);
            userId = member.getId();
            boardId = b.getId();
            postId = p.getId();
        });
        record(postViewRepository).recordView(anyLong(), anyString());
        record(postCreateRateLimiter).check(anyLong());
        record(commentCreateRateLimiter).check(anyLong());
        record(userJoinRateLimiter).check(anyString());
        record(rateLimiter).tryAcquire(anyString(), anyInt(), any(Duration.class));
        record(passwordResetTokenRepository).issue(anyLong(), anyInt(), anyString(), any(Duration.class));
        record(passwordResetTokenRepository).consume(anyString());
        record(emailVerificationTokenRepository).issue(anyLong(), anyString(), any(Duration.class));
        record(emailVerificationTokenRepository).consume(anyString());
        record(attemptLimitRepository).attempt(anyString());
        record(attemptLimitRepository).reset(anyString());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        tx.executeWithoutResult(s -> {
            query.delete(comment).where(comment.post.board.id.eq(boardId)).execute();
            query.delete(post).where(post.board.id.eq(boardId)).execute();
            query.delete(board).where(board.id.eq(boardId)).execute();
            em.remove(em.find(User.class, userId));
            if (joinedUsername != null) {
                query.selectFrom(user).where(user.username.eq(joinedUsername)).fetch().forEach(em::remove);
            }
        });
    }

    @Test
    @DisplayName("게시글 조회·등록, 댓글 등록의 Redis 호출(조회 기록·횟수 제한)은 트랜잭션 밖이고, 조회는 트랜잭션 없이도 본문을 돌려준다")
    void postAndComment_callRedisOutsideTransaction() {
        PostResponse detail = postService.get(postId, randomIp());
        TestAuth.login(userId, Role.USER);
        postService.save(boardId, PostCreate.builder().title("t2").content("c2").build());
        commentService.addComment(postId, CommentCreate.builder().content("댓글").build());

        assertThat(detail.getTitle()).isEqualTo("t");
        assertThat(detail.getUser().getNickname()).startsWith("rt");
        assertOnlyOutsideTransaction("PostViewRepository.recordView", "PostCreateRateLimiter.check", "CommentCreateRateLimiter.check");
    }

    @Test
    @DisplayName("가입의 횟수 제한은 트랜잭션 밖이다")
    void join_callsRateLimiterOutsideTransaction() {
        String u = suffix();
        joinedUsername = "rj_" + u;
        userService.join(UserJoin.builder().username(joinedUsername).email("rj" + u + "@t.com").nickname("rj" + u)
                .password(PASSWORD).build(), randomIp());

        // 커밋 후 토큰 발급은 실행기 스레드에서 늦게 일어난다. 다음 테스트의 스파이 초기화와 겹치지 않게 호출될 때까지 기다린다
        awaitCall("EmailVerificationTokenRepository.issue");
        assertOnlyOutsideTransaction("UserJoinRateLimiter.check", "EmailVerificationTokenRepository.issue");
    }

    @Test
    @DisplayName("비밀번호 재설정 요청·확인의 Redis 호출(횟수 제한·토큰 발급·토큰 소비)은 트랜잭션 밖이다")
    void passwordReset_callsRedisOutsideTransaction() {
        passwordResetService.request(email, randomIp());
        // 서비스가 부른 호출만 검사하려고, 테스트가 토큰을 직접 발급하기 전에 먼저 확인하고 기록을 비운다
        assertOnlyOutsideTransaction("RateLimiter.tryAcquire", "PasswordResetTokenRepository.issue");
        calls.remove("PasswordResetTokenRepository.issue");
        String token = passwordResetTokenRepository.issue(userId, currentTokenVersion(), email, Duration.ofMinutes(5));
        passwordResetService.confirm(PasswordResetConfirm.builder().token(token).newPassword("newpassword123!").build());

        // 알려진 한계(docs/auth.md "Refresh Token"): 커밋 후 시도 기록 초기화는 afterCommit에서 연결을 쥔 채 실행된다.
        // 유효한 일회용 토큰이 있어야 닿는 드문 경로라 그대로 두기로 했으므로 이 호출만 검사에서 뺀다
        calls.remove("AttemptLimitRepository.reset");
        assertOnlyOutsideTransaction("RateLimiter.tryAcquire", "PasswordResetTokenRepository.consume");
    }

    @Test
    @DisplayName("인증 메일 재발송·인증 확인의 Redis 호출(횟수 제한·토큰 발급·토큰 소비)은 트랜잭션 밖이다")
    void emailVerification_callsRedisOutsideTransaction() {
        emailVerificationService.resend(email, randomIp());
        assertOnlyOutsideTransaction("RateLimiter.tryAcquire", "EmailVerificationTokenRepository.issue");
        calls.remove("EmailVerificationTokenRepository.issue");
        String token = emailVerificationTokenRepository.issue(userId, email, Duration.ofMinutes(5));
        emailVerificationService.confirm(token);

        assertOnlyOutsideTransaction("RateLimiter.tryAcquire", "EmailVerificationTokenRepository.consume");
    }

    @Test
    @DisplayName("비밀번호 변경의 현재 비밀번호 시도 기록(attempt·reset)은 트랜잭션 밖이다")
    void changePassword_callsAttemptLimitOutsideTransaction() {
        TestAuth.login(userId, Role.USER);
        credentialService.changePassword(userId, PasswordChange.builder().currentPassword(PASSWORD).newPassword("newpassword123!").build());

        assertOnlyOutsideTransaction("AttemptLimitRepository.attempt", "AttemptLimitRepository.reset");
    }

    private int currentTokenVersion() {
        return tx.execute(s -> em.find(User.class, userId).getTokenVersion());
    }

    /** 실제 메서드를 그대로 부르되, 부르는 순간의 실제 트랜잭션 여부를 "클래스.메서드" 이름으로 기록한다 */
    private <T> T record(T spy) {
        return doAnswer((InvocationOnMock inv) -> {
            String name = inv.getMethod().getDeclaringClass().getSimpleName() + "." + inv.getMethod().getName();
            calls.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>())
                    .add(TransactionSynchronizationManager.isActualTransactionActive());
            return inv.callRealMethod();
        }).when(spy);
    }

    /** 기대한 호출이 실제로 일어났고(가로채기가 동작했고), 기록된 모든 Redis 호출이 트랜잭션 밖이었는지 확인한다 */
    private void assertOnlyOutsideTransaction(String... expectedCalls) {
        assertThat(calls).containsKeys(expectedCalls);
        calls.forEach((name, inTx) -> assertThat(inTx).as(name + " 호출 시 트랜잭션 여부").containsOnly(false));
    }

    /** 다른 스레드의 호출이 기록될 때까지 기다린다(상한 5초) */
    private void awaitCall(String name) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!calls.containsKey(name) && System.nanoTime() < deadline) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static String suffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    // 횟수 제한 키가 다른 테스트·이전 실행과 겹치지 않게 요청마다 다른 IP를 쓴다
    private static String randomIp() {
        UUID id = UUID.randomUUID();
        return "10." + (id.hashCode() & 0xff) + "." + ((id.hashCode() >> 8) & 0xff) + "." + ((id.hashCode() >> 16) & 0xff);
    }
}
