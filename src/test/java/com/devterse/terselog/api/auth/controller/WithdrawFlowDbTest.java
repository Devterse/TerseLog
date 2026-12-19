package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.dto.request.UserWithdraw;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.service.CredentialService;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.support.TestAuth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 회원 탈퇴(DELETE /api/v1/users/{id})를 실제 필터 체인·직렬화·MariaDB·Redis로 확인한다.
 * 탈퇴는 트랜잭션 밖에서 호출돼야(READ_COMMITTED는 deleteUser가 직접 시작) 하므로 테스트 트랜잭션을 쓰지 않고,
 * 만든 회원과 시도 기록은 {@link #cleanup()}에서 지운다. 마지막 관리자 판정이 필요한 시나리오는 개발 DB에 기존 활성 관리자가 있으면 건너뛴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WithdrawFlowDbTest {

    static final String PASSWORD = "password1";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwtUtil;
    @Autowired AttemptLimitRepository attemptLimitRepository;
    @Autowired CredentialService credentialService;

    final List<Long> created = new ArrayList<>();

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        created.forEach(id -> attemptLimitRepository.reset(AttemptLimitRepository.passwordChangeKey(id)));
        userRepository.deleteAllById(created);
        created.clear();
    }

    private User saveUser(Role role) {
        String s = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(User.builder().username("w" + s).email(s + "@wd.test").nickname("w" + s)
                .password(passwordEncoder.encode(PASSWORD)).roles(Set.of(role)).build());
        created.add(user.getId());
        return user;
    }

    private String bearer(User u, Role role) {
        return "Bearer " + jwtUtil.createAccessToken(u.getId(), u.getUsername(), Set.of(role.name()), u.getTokenVersion());
    }

    private ResultActions withdraw(Long targetId, String token, String password) throws Exception {
        return mockMvc.perform(delete("/api/v1/users/" + targetId).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"" + password + "\"}"));
    }

    private User reload(Long id) {
        return userRepository.findById(id).orElseThrow();
    }

    @Test
    @DisplayName("본인이 올바른 비밀번호로 탈퇴하면 200(u006)이고 익명화되며 기존 토큰은 401이다")
    void self_ok() throws Exception {
        User user = saveUser(Role.USER);
        String token = bearer(user, Role.USER);
        int versionBefore = user.getTokenVersion();

        withdraw(user.getId(), token, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value("u006"));

        User after = reload(user.getId());
        assertThat(after.isDeleted()).isTrue();
        assertThat(after.getUsername()).isNotEqualTo(user.getUsername());
        assertThat(after.getTokenVersion()).isGreaterThan(versionBefore);
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", token)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("틀린 비밀번호는 400(u009)이고 회원은 그대로 활성이다")
    void self_wrongPassword() throws Exception {
        User user = saveUser(Role.USER);

        withdraw(user.getId(), bearer(user, Role.USER), "wrongpassword")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("u009"));

        User after = reload(user.getId());
        assertThat(after.isDeleted()).isFalse();
        assertThat(after.getUsername()).isEqualTo(user.getUsername());
        assertThat(after.getTokenVersion()).isEqualTo(user.getTokenVersion());
    }

    @Test
    @DisplayName("본문이 없으면 400(1000), currentPassword가 비었으면 400(1001)이고 회원은 그대로다(실제 직렬화)")
    void invalidBody() throws Exception {
        User user = saveUser(Role.USER);
        String token = bearer(user, Role.USER);

        mockMvc.perform(delete("/api/v1/users/" + user.getId()).header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"));
        withdraw(user.getId(), token, "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));

        assertThat(reload(user.getId()).isDeleted()).isFalse();
    }

    @Test
    @DisplayName("관리자가 타인을 탈퇴시킬 때는 관리자 비밀번호로 확인한다(대상의 비밀번호만 아는 경우는 u009)")
    void adminOther() throws Exception {
        User admin = saveUser(Role.ADMIN);
        User target = saveUser(Role.USER);
        // 두 계정의 비밀번호를 구분하려고 대상의 비밀번호를 바꾼다
        target.changePassword(passwordEncoder.encode("targetpassword1"));
        userRepository.saveAndFlush(target);
        String adminToken = bearer(admin, Role.ADMIN);

        withdraw(target.getId(), adminToken, "targetpassword1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("u009"));
        assertThat(reload(target.getId()).isDeleted()).isFalse();

        withdraw(target.getId(), adminToken, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("u006"));
        assertThat(reload(target.getId()).isDeleted()).isTrue();
        assertThat(reload(admin.getId()).isDeleted()).isFalse();
    }

    @Test
    @DisplayName("비관리자가 남을 탈퇴시키려 하면 403(a013)이고 대상은 그대로다")
    void nonAdminOther_forbidden() throws Exception {
        User actor = saveUser(Role.USER);
        User target = saveUser(Role.USER);

        withdraw(target.getId(), bearer(actor, Role.USER), PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("a013"));

        assertThat(reload(target.getId()).isDeleted()).isFalse();
    }

    @Test
    @DisplayName("토큰이 없으면 본문이 있어도 401이다")
    void noToken_401() throws Exception {
        mockMvc.perform(delete("/api/v1/users/1").contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("a009"));
    }

    @Test
    @DisplayName("틀린 시도가 한도를 넘으면 429(u013)이 되고, 그 뒤에는 올바른 비밀번호도 429이며 회원은 탈퇴되지 않는다")
    void attemptLimit_locksWithdrawal() throws Exception {
        User user = saveUser(Role.USER);
        String token = bearer(user, Role.USER);

        int lockedAt = -1;
        for (int i = 1; i <= 30 && lockedAt < 0; i++) {
            String code = withdrawCode(user.getId(), token, "wrongpassword");
            if (code.equals("u013")) {
                lockedAt = i;
            } else {
                assertThat(code).as("한도 안의 시도 %d", i).isEqualTo("u009");
            }
        }
        assertThat(lockedAt).as("한도 안에 잠겨야 한다").isPositive();
        // 한도를 처음 넘으면 모든 세션이 무효화되므로(tokenVersion 증가) 같은 토큰은 이제 401이다. 새 토큰으로 다시 확인한다
        User refreshed = reload(user.getId());
        assertThat(refreshed.getTokenVersion()).isGreaterThan(user.getTokenVersion());
        withdraw(user.getId(), bearer(refreshed, Role.USER), PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("u013"));
        assertThat(reload(user.getId()).isDeleted()).isFalse();
    }

    private String withdrawCode(Long id, String token, String password) throws Exception {
        String body = withdraw(id, token, password).andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        return m.find() ? m.group(1) : body;
    }

    @Test
    @DisplayName("마지막 활성 관리자는 올바른 비밀번호여도 409(u016)이고 탈퇴되지 않는다")
    void lastAdmin_409() throws Exception {
        Assumptions.assumeFalse(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN),
                "개발 DB에 기존 활성 관리자가 있으면 '마지막 관리자' 판정이 달라져 건너뜀");
        User admin = saveUser(Role.ADMIN);

        withdraw(admin.getId(), bearer(admin, Role.ADMIN), PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("u016"));

        assertThat(reload(admin.getId()).isDeleted()).isFalse();
    }

    @Test
    @DisplayName("관리자 둘이 CredentialService.withdraw(트랜잭션 밖)로 동시에 본인 탈퇴해도 하나만 성공하고 하나는 409(u016)이다")
    void concurrentAdminSelfWithdrawal_keepsOneAdmin() throws Exception {
        Assumptions.assumeFalse(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN),
                "개발 DB에 기존 활성 관리자가 있으면 '마지막 관리자' 판정이 달라져 건너뜀");
        for (int i = 0; i < 10; i++) {
            User a = saveUser(Role.ADMIN);
            User b = saveUser(Role.ADMIN);

            List<String> results = runConcurrently(List.of(a.getId(), b.getId()));

            assertThat(results).as("반복 %d", i).containsExactlyInAnyOrder("OK", "u016");
            long active = List.of(a.getId(), b.getId()).stream().filter(id -> !reload(id).isDeleted()).count();
            assertThat(active).as("반복 %d", i).isEqualTo(1);
            // 다음 반복에서 '기존 관리자 없음' 전제가 유지되도록 이번에 만든 회원을 지운다
            userRepository.deleteAllById(List.of(a.getId(), b.getId()));
            created.removeAll(List.of(a.getId(), b.getId()));
        }
    }

    private List<String> runConcurrently(List<Long> actorIds) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actorIds.size());
        CountDownLatch ready = new CountDownLatch(actorIds.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Long id : actorIds) {
            Callable<String> task = () -> {
                TestAuth.login(id, Role.ADMIN);
                try {
                    ready.countDown();
                    start.await();
                    credentialService.withdraw(id, UserWithdraw.builder().currentPassword(PASSWORD).build());
                    return "OK";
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
                results.add(f.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        return results;
    }
}
