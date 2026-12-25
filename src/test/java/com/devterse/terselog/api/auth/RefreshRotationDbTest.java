package com.devterse.terselog.api.auth;

import com.devterse.terselog.api.auth.jwt.JwtProperties;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Refresh Token 로테이션을 필터·서비스·실제 DB·Redis까지 이어서 확인한다. 재사용 탐지의 세션 무효화는 별도 트랜잭션(REQUIRES_NEW)이라
 * 테스트 트랜잭션을 쓰지 않고, 만든 회원과 토큰은 직접 지운다(재사용 표시는 TTL로 사라진다).
 */
@SpringBootTest
@AutoConfigureMockMvc
class RefreshRotationDbTest {

    private static final String REFRESH_COOKIE = "refreshToken";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired JwtProperties jwtProperties;

    User user;

    @BeforeEach
    void setUp() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        user = userRepository.saveAndFlush(User.builder().username("r" + s).email(s + "@t.com").nickname("r" + s)
                .password("enc").roles(Set.of(Role.USER)).build());
    }

    @AfterEach
    void tearDown() {
        refreshTokenRepository.deleteAllByUserId(user.getId());
        userRepository.deleteById(user.getId());
    }

    private RefreshTokenOwner owner(Instant sessionStartedAt) {
        return new RefreshTokenOwner(user.getId(), user.getTokenVersion(), Instant.ofEpochSecond(sessionStartedAt.getEpochSecond()));
    }

    private String startSession(Instant startedAt) {
        return refreshTokenRepository.issue(owner(startedAt), Duration.ofMinutes(10));
    }

    private MockHttpServletResponse call(String path, String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth" + path).cookie(new Cookie(REFRESH_COOKIE, token))).andReturn().getResponse();
    }

    private String refreshOk(String token) throws Exception {
        MockHttpServletResponse response = call("/refresh", token);
        assertThat(response.getStatus()).isEqualTo(200);
        return response.getCookie(REFRESH_COOKIE).getValue();
    }

    private void assertRejected(String token, String code) throws Exception {
        MockHttpServletResponse response = call("/refresh", token);
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("\"" + code + "\"");
    }

    @Test
    @DisplayName("갱신 응답을 못 받고 옛 쿠키로 바로 다시 갱신해도 로그인이 유지된다(빠른 새로고침)")
    void lostResponse_thenRetryWithOldCookie() throws Exception {
        String old = startSession(Instant.now());
        refreshOk(old);

        String second = refreshOk(old);
        String third = refreshOk(old);

        assertThat(second).isNotEqualTo(third);
        refreshOk(third);
    }

    @Test
    @DisplayName("같은 쿠키로 동시에 갱신한 요청이 모두 성공하고 서로 다른 토큰을 받는다")
    void concurrentRefresh_allSucceed() throws Exception {
        String old = startSession(Instant.now());
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return refreshOk(old);
                }));
            }
            start.countDown();
            List<String> tokens = new ArrayList<>();
            for (Future<String> f : futures) tokens.add(f.get(20, TimeUnit.SECONDS));
            assertThat(tokens).doesNotHaveDuplicates().hasSize(n);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("로그아웃하면 직전에 폐기된 쿠키로 바로 갱신해도 로그아웃한 세션이 살아나지 않고, 다른 기기 세션은 유지된다")
    void logout_thenOldCookie() throws Exception {
        String old = startSession(Instant.now());
        String otherDevice = startSession(Instant.now().minusSeconds(60));
        String current = refreshOk(old);

        assertThat(call("/logout", current).getStatus()).isEqualTo(200);

        assertRejected(old, "a007");
        assertRejected(current, "a007");
        refreshOk(otherDevice);
    }

    @Test
    @DisplayName("갱신 응답을 못 받아 옛 쿠키로 로그아웃해도 그 쿠키로 다시 갱신할 수 없다")
    void logoutWithRotatedCookie_thenOldCookie() throws Exception {
        String old = startSession(Instant.now());
        refreshOk(old);

        call("/logout", old);

        assertRejected(old, "a007");
    }

    @Test
    @DisplayName("grace 안에 다시 발급받아도 폐기 시각은 늘어나지 않고, grace가 지난 옛 쿠키는 모든 세션을 끊는다(a015)")
    void reuseAfterGrace_revokesAll() throws Exception {
        String old = startSession(Instant.now());
        Instant rotatedAt = Instant.now().minus(jwtProperties.getRefreshReuseGrace()).plusSeconds(3);
        refreshTokenRepository.rotateAndGetOwner(old, rotatedAt, Duration.ofMinutes(1));
        String reissued = refreshOk(old);
        assertThat(refreshTokenRepository.findRotated(old).orElseThrow(AssertionError::new).rotatedAt().toEpochMilli())
                .isEqualTo(rotatedAt.toEpochMilli());

        Thread.sleep(3100);   // 남은 grace(3초)를 넘긴다

        assertRejected(old, "a015");
        assertRejected(reissued, "a007");
        assertThat(userRepository.findById(user.getId()).orElseThrow(AssertionError::new).getTokenVersion())
                .isEqualTo(user.getTokenVersion() + 1);
    }
}
