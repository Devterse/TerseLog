package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.service.SessionRevocationService;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 관리자 수를 바꾸는 작업(역할 변경·탈퇴)의 동시 실행을 실제 MariaDB로 확인한다.
 * 서비스 프록시를 트랜잭션 없이 호출해 READ_COMMITTED·락 경로가 실제로 적용되게 하고(테스트 트랜잭션 NOT_SUPPORTED),
 * 시나리오마다 새 회원을 만들어 {@link #REPEAT}번 반복한 뒤 지운다. 로컬 개발 DB에 관리자가 이미 있어도 영향 없게
 * 단언은 테스트가 만든 회원 기준이다(단, 마지막 관리자 판정이 필요한 시나리오 b는 남은 활성 관리자가 없는지 먼저 확인한다).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, UserService.class, SessionRevocationService.class})
class UserRoleConcurrencyDbTest {

    static final int REPEAT = 20;
    static final String ACCESS_DENIED = "a013";
    static final String LAST_ADMIN = "u016";
    static final String NOT_FOUND = "u003";
    static final String OK = "OK";

    @org.springframework.test.context.bean.override.mockito.MockitoBean UserJoinRateLimiter joinRateLimiter;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired UserRepository userRepository;
    @Autowired UserService userService;
    @MockitoBean PasswordEncoder passwordEncoder;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;

    final List<Long> created = new ArrayList<>();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        cleanup();
    }

    // ---------- 도우미 ----------

    private Long newUser(Role role) {
        String u = UUID.randomUUID().toString().substring(0, 10);
        Long id = tx.execute(s -> {
            User user = User.builder().username("r" + u).email(u + "@r.com").nickname("r" + u).password("pw")
                    .roles(Set.of(role)).build();
            em.persist(user);
            return user.getId();
        });
        created.add(id);
        return id;
    }

    private void cleanup() {
        if (created.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(s -> created.forEach(id -> {
            User user = em.find(User.class, id);
            if (user != null) {
                em.remove(user);
            }
        }));
        created.clear();
    }

    private User load(Long id) {
        return tx.execute(s -> {
            User u = em.find(User.class, id);
            em.refresh(u);
            u.getRoles().size();
            return u;
        });
    }

    private boolean activeAdmin(Long id) {
        User u = load(id);
        return u.isAdmin() && !u.isDeleted();
    }

    private long activeAdmins(Long... ids) {
        return Arrays.stream(ids).filter(this::activeAdmin).count();
    }

    /** 요청 하나: 로그인 회원 id·토큰 역할과 실행할 작업. 결과는 "OK", 응답 코드(a013 등), 또는 "OTHER:예외클래스:메시지"다. */
    private record Call(Long actorId, Role tokenRole, Runnable action) {
    }

    private List<String> runConcurrently(List<Call> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch ready = new CountDownLatch(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Call call : calls) {
            Callable<String> task = () -> {
                TestAuth.login(call.actorId(), call.tokenRole());   // SecurityContext는 스레드마다 따로다
                try {
                    ready.countDown();
                    start.await();
                    call.action().run();
                    return OK;
                } catch (CustomException e) {
                    return e.getCodeData().getCode();
                } catch (Throwable e) {
                    return "OTHER:" + e.getClass().getName() + ":" + e.getMessage();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            futures.add(pool.submit(task));
        }
        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        List<String> results = new ArrayList<>();
        try {
            for (Future<String> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));   // 데드락·무한 대기면 여기서 TimeoutException
            }
        } finally {
            pool.shutdownNow();
        }
        return results;
    }

    private static void assertNoUnexpected(List<String> results, String... allowed) {
        Set<String> ok = Set.of(allowed);
        assertThat(results).as("허용된 결과만 나와야 한다(OTHER는 500·1213 등)").allMatch(ok::contains);
    }

    private final TreeMap<String, Integer> tally = new TreeMap<>();

    private void record(String scenario, List<String> results) {
        tally.merge(scenario + " " + results.stream().sorted().toList(), 1, Integer::sum);
    }

    @AfterEach
    void printTally() {
        tally.forEach((k, v) -> System.out.println("[동시성 결과] " + k + " x" + v));
    }

    private Call revoke(Long actor, Long target) {
        return new Call(actor, Role.ADMIN, () -> userService.changeRole(target, Role.USER));
    }

    private Call grant(Long actor, Long target) {
        return new Call(actor, Role.ADMIN, () -> userService.changeRole(target, Role.ADMIN));
    }

    private Call withdrawSelf(Long id, Role tokenRole) {
        return new Call(id, tokenRole, () -> userService.deleteUser(id));
    }

    // ---------- 시나리오 ----------

    @Test
    @DisplayName("a. 관리자 둘이 동시에 서로 회수하면 정확히 하나만 성공하고 하나는 403(a013), 둘 중 한 명은 관리자로 남는다")
    void a_mutualRevoke() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            Mockito.clearInvocations(refreshTokenRepository);

            List<String> results = runConcurrently(List.of(revoke(a, b), revoke(b, a)));

            record("a", results);
            assertNoUnexpected(results, OK, ACCESS_DENIED);
            assertThat(results).as("반복 %d", i).containsExactlyInAnyOrder(OK, ACCESS_DENIED);
            assertThat(activeAdmins(a, b)).as("반복 %d", i).isEqualTo(1);
            // 회수당한 쪽(= 403을 받은 쪽)의 토큰이 무효화되고 Refresh Token은 커밋 후 한 번만 지워진다
            Long loser = results.get(0).equals(ACCESS_DENIED) ? a : b;
            assertThat(activeAdmin(loser)).isFalse();
            assertThat(load(loser).getTokenVersion()).isEqualTo(1);
            Mockito.verify(refreshTokenRepository, Mockito.times(1)).deleteAllByUserId(loser);
            Mockito.verifyNoMoreInteractions(refreshTokenRepository);
            cleanup();
        }
    }

    @Test
    @DisplayName("b. 관리자가 둘뿐일 때 동시에 본인 탈퇴하면 하나는 성공, 하나는 409(u016)이고 활성 관리자는 1명이 남는다")
    void b_concurrentSelfWithdrawal() throws Exception {
        assertNoActiveAdmin();
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(withdrawSelf(a, Role.ADMIN), withdrawSelf(b, Role.ADMIN)));

            record("b", results);
            assertNoUnexpected(results, OK, LAST_ADMIN);
            assertThat(results).as("반복 %d", i).containsExactlyInAnyOrder(OK, LAST_ADMIN);
            assertThat(activeAdmins(a, b)).as("반복 %d", i).isEqualTo(1);
            assertThat(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).isTrue();
            cleanup();
        }
    }

    @Test
    @DisplayName("c. A가 B를 회수하는 동안 B가 본인 탈퇴해도 A는 관리자로 남고 1213·500이 없다")
    void c_revokeVersusSelfWithdrawal() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(revoke(a, b), withdrawSelf(b, Role.ADMIN)));

            record("c", results);
            // 회수가 먼저면 B는 일반 회원으로 탈퇴(OK), 탈퇴가 먼저면 회수는 탈퇴한 대상이라 404. A는 어느 쪽이든 마지막 관리자가 아니다
            assertThat(results.get(0)).as("회수 결과 반복 %d", i).isIn(OK, NOT_FOUND);
            assertThat(results.get(1)).as("탈퇴 결과 반복 %d", i).isEqualTo(OK);
            assertThat(activeAdmin(a)).as("반복 %d", i).isTrue();
            assertThat(load(b).isDeleted()).isTrue();
            assertThat(activeAdmins(a, b)).isGreaterThanOrEqualTo(1);
            cleanup();
        }
    }

    @Test
    @DisplayName("d1. 관리자 대상에 회수와 부여가 동시에 오면 둘 다 200이고 최종 역할은 하나이며 tokenVersion과 일치한다")
    void d1_revokeVersusGrant_onAdminTarget() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            Long t = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(revoke(a, t), grant(b, t)));

            record("d1", results);
            assertThat(results).as("반복 %d", i).containsExactly(OK, OK);
            User target = load(t);
            assertThat(target.getRoles()).as("역할이 {USER}·{ADMIN} 중 하나여야 한다").hasSize(1);
            // 어느 순서든 회수는 정확히 한 번 유효했다(부여 -> 회수는 부여가 no-op, 회수 -> 부여는 회수 후 재부여)
            assertThat(target.getTokenVersion()).as("반복 %d", i).isEqualTo(1);
            assertThat(activeAdmins(a, b)).isEqualTo(2);
            cleanup();
        }
    }

    @Test
    @DisplayName("d2. 일반 회원 대상에 회수와 부여가 동시에 오면 최종 역할과 tokenVersion이 서로 맞는다(ADMIN이면 0, USER면 1)")
    void d2_revokeVersusGrant_onUserTarget() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            Long t = newUser(Role.USER);

            List<String> results = runConcurrently(List.of(revoke(a, t), grant(b, t)));

            record("d2", results);
            assertThat(results).as("반복 %d", i).containsExactly(OK, OK);
            User target = load(t);
            assertThat(target.getRoles()).hasSize(1);
            if (target.getRole() == Role.ADMIN) {
                assertThat(target.getTokenVersion()).as("회수(no-op) -> 부여 순서").isZero();
            } else {
                assertThat(target.getTokenVersion()).as("부여 -> 회수 순서").isEqualTo(1);
            }
            cleanup();
        }
    }

    @Test
    @DisplayName("e. 관리자 셋이 A->B, B->C, C->A로 동시에 회수해도 관리자는 1명 이상 남고 실패는 403(a013)뿐이다")
    void e_cyclicRevoke() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            Long c = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(revoke(a, b), revoke(b, c), revoke(c, a)));

            record("e", results);
            assertNoUnexpected(results, OK, ACCESS_DENIED);
            assertThat(activeAdmins(a, b, c)).as("반복 %d", i).isGreaterThanOrEqualTo(1);
            // 성공(OK)한 요청 수만큼의 관리자가 줄 수 있다(이미 USER인 대상 no-op 제외). 한 명은 반드시 남는다
            assertThat(results).contains(OK);
            cleanup();
        }
    }

    @Test
    @DisplayName("f. 일반 회원 여러 명의 탈퇴가 관리자 상호 회수와 동시에 와도 데드락 없이 끝난다")
    void f_memberWithdrawalsVersusAdminOps() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            List<Long> members = new ArrayList<>();
            for (int m = 0; m < 6; m++) {
                members.add(newUser(Role.USER));
            }
            List<Call> calls = new ArrayList<>(List.of(revoke(a, b), revoke(b, a)));
            members.forEach(m -> calls.add(withdrawSelf(m, Role.USER)));
            Collections.shuffle(calls);

            List<String> results = runConcurrently(calls);

            record("f", results);
            assertNoUnexpected(results, OK, ACCESS_DENIED);
            assertThat(results.stream().filter(ACCESS_DENIED::equals).count()).as("반복 %d", i).isEqualTo(1);
            members.forEach(m -> assertThat(load(m).isDeleted()).isTrue());
            assertThat(activeAdmins(a, b)).isEqualTo(1);
            cleanup();
        }
    }

    @Test
    @DisplayName("g. 회수는 커밋 후 Refresh Token을 지우고, 거부된 회수·멱등 호출·부여는 지우지 않는다")
    void g_refreshDeletionOnlyOnEffectiveRevoke() {
        Long a = newUser(Role.ADMIN);
        Long b = newUser(Role.ADMIN);
        Long m = newUser(Role.USER);
        TestAuth.login(a, Role.ADMIN);

        userService.changeRole(m, Role.ADMIN);   // 부여
        userService.changeRole(m, Role.ADMIN);   // 멱등
        Mockito.verifyNoInteractions(refreshTokenRepository);

        userService.changeRole(b, Role.USER);    // 회수
        Mockito.verify(refreshTokenRepository).deleteAllByUserId(b);
        userService.changeRole(b, Role.USER);    // 이미 USER: 멱등
        Mockito.verifyNoMoreInteractions(refreshTokenRepository);

        assertThat(load(b).getTokenVersion()).isEqualTo(1);
        assertThat(load(m).getTokenVersion()).isZero();
        assertThat(activeAdmin(m)).isTrue();
    }

    private Call withdrawOther(Long actor, Long target) {
        return new Call(actor, Role.ADMIN, () -> userService.deleteUser(target));
    }

    @Test
    @DisplayName("h1. A가 C를 탈퇴시키는 동안 C가 A를 회수하면, 회수가 먼저면 탈퇴 403(a013)·C 유지, 탈퇴가 먼저면 회수도 403(a013, 호출자 C가 탈퇴)이고 관리자는 1명 이상 남는다")
    void h1_withdrawOtherVersusRevokeBack() throws Exception {
        int revokeFirst = 0;
        int withdrawFirst = 0;
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long c = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(withdrawOther(a, c), revoke(c, a)));

            record("h1", results);
            String withdraw = results.get(0);
            String revokeResult = results.get(1);
            assertNoUnexpected(results, OK, ACCESS_DENIED);
            if (OK.equals(revokeResult)) {
                // 회수가 먼저: A가 USER가 되어 탈퇴 요청은 호출자 재확인에서 403, C는 활성 관리자 유지
                revokeFirst++;
                assertThat(withdraw).as("반복 %d", i).isEqualTo(ACCESS_DENIED);
                assertThat(activeAdmin(c)).isTrue();
                assertThat(load(c).isDeleted()).isFalse();
                assertThat(activeAdmin(a)).isFalse();
            } else {
                // 탈퇴가 먼저: C가 탈퇴해 회수 요청은 호출자 재확인에서 403(대상 확인까지 가지 않아 404가 아니다), A는 관리자 유지
                withdrawFirst++;
                assertThat(withdraw).as("반복 %d", i).isEqualTo(OK);
                assertThat(revokeResult).isEqualTo(ACCESS_DENIED);
                assertThat(load(c).isDeleted()).isTrue();
                assertThat(activeAdmin(a)).isTrue();
            }
            assertThat(activeAdmins(a, c)).as("반복 %d", i).isGreaterThanOrEqualTo(1);
            cleanup();
        }
        System.out.println("[동시성 결과] h1 회수 먼저 " + revokeFirst + ", 탈퇴 먼저 " + withdrawFirst);
    }

    @Test
    @DisplayName("h2. A가 C를 탈퇴시키는 동안 다른 관리자 B가 C를 회수하면, 탈퇴가 먼저면 회수 404(u003), 회수가 먼저면 둘 다 성공하고 관리자 A·B는 유지된다")
    void h2_withdrawVersusRevokeSameTarget() throws Exception {
        for (int i = 0; i < REPEAT; i++) {
            Long a = newUser(Role.ADMIN);
            Long b = newUser(Role.ADMIN);
            Long c = newUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(withdrawOther(a, c), revoke(b, c)));

            record("h2", results);
            assertThat(results.get(0)).as("탈퇴 결과 반복 %d", i).isEqualTo(OK);
            assertThat(results.get(1)).as("회수 결과 반복 %d", i).isIn(OK, NOT_FOUND);
            assertThat(load(c).isDeleted()).isTrue();
            assertThat(activeAdmin(c)).isFalse();
            assertThat(activeAdmins(a, b)).isEqualTo(2);
            cleanup();
        }
    }

    // '마지막 관리자' 판정은 다른 활성 관리자가 없어야 성립한다. 남아 있으면 다른 테스트가 정리하지 않은 것이므로 건너뛰지 않고 실패시킨다
    private void assertNoActiveAdmin() {
        assertThat(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).as("다른 테스트가 남긴 활성 관리자").isFalse();
    }
}
