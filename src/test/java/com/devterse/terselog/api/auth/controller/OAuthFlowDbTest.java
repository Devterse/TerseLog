package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.repository.MailTokenRepository;
import com.devterse.terselog.api.auth.repository.SocialAccountRepository;
import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 구글·GitHub 로그인을 실제 필터 체인·HTTP 통신·MariaDB·Redis로 확인한다. 제공자만 가짜다({@link FakeOAuthServer}).
 * 요청 횟수 제한이 테스트끼리 섞이지 않게 테스트마다 다른 IP를 쓴다.
 */
@SpringBootTest(properties = {"app.oauth.ip-request-limit=5", "app.oauth.redirect-base=https://front.test/oauth/callback"})
@AutoConfigureMockMvc
class OAuthFlowDbTest {

    static final FakeOAuthServer SERVER = new FakeOAuthServer();
    static final AtomicInteger IP = new AtomicInteger();
    static final String BASE = "/api/v1/auth/oauth";
    static final String PASSWORD = "password1";

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        for (String provider : List.of("google", "github")) {
            String prefix = "app.oauth.providers." + provider + ".";
            registry.add(prefix + "client-id", () -> FakeOAuthServer.CLIENT_ID);
            registry.add(prefix + "client-secret", () -> FakeOAuthServer.CLIENT_SECRET);
            registry.add(prefix + "token-uri", () -> SERVER.url("/" + provider + "/token"));
            registry.add(prefix + "user-uri", () -> SERVER.url("/user"));
        }
        registry.add("app.oauth.providers.github.emails-uri", () -> SERVER.url("/emails"));
    }

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired SocialAccountRepository socialAccountRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwtUtil;
    @Autowired MailTokenRepository mailTokenRepository;
    @Autowired StringRedisTemplate redisTemplate;

    final String id = UUID.randomUUID().toString().substring(0, 8);
    final String email = id + "@social.test";
    final String nickname = "s" + id;
    final String ip = "10.77.0." + IP.incrementAndGet();
    final List<Long> created = new ArrayList<>();

    @AfterAll
    static void stopServer() {
        SERVER.stop();
    }

    @AfterEach
    void cleanup() {
        SERVER.broken = false;
        userRepository.findIdByEmail(email).ifPresent(found -> created.add(found.getId()));
        socialAccountRepository.deleteAll();
        userRepository.deleteAllById(created);
    }

    /** 시작 요청의 결과. cookie는 브라우저에 심긴 값 */
    private record Started(Map<String, String> params, Cookie cookie) {
        String state() {
            return params.get("state");
        }
    }

    private MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private Started start(String path, String bearer) throws Exception {
        MockHttpServletRequestBuilder request = json(BASE + path, "{}");
        MockHttpServletResponse response = mockMvc.perform(bearer == null ? request : request.header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse();
        String url = JsonPath.read(response.getContentAsString(), "$.data.authorizationUrl");
        return new Started(FakeOAuthServer.parse(URI.create(url).getRawQuery()), response.getCookie("oauthState"));
    }

    private ResultActions finish(String path, String code, String state, Cookie cookie, String bearer) throws Exception {
        MockHttpServletRequestBuilder request = json(BASE + path, "{\"code\":\"" + code + "\",\"state\":\"" + state + "\"}");
        if (cookie != null) {
            request.cookie(cookie);
        }
        return mockMvc.perform(bearer == null ? request : request.header("Authorization", bearer));
    }

    private ResultActions google(String sub, String mail, boolean verified) throws Exception {
        Started started = start("/google/start", null);
        String code = SERVER.approve(started.params(), googleUser(sub, mail, verified), null);
        return finish("/google/login", code, started.state(), started.cookie(), null);
    }

    private static String googleUser(String sub, String mail, boolean verified) {
        return "{\"sub\":\"" + sub + "\",\"email\":\"" + mail + "\",\"email_verified\":" + verified + ",\"name\":\"무시할 이름\"}";
    }

    private ResultActions github(long githubId, String emailsJson) throws Exception {
        Started started = start("/github/start", null);
        String code = SERVER.approve(started.params(), "{\"id\":" + githubId + ",\"login\":\"x\",\"email\":null}", emailsJson);
        return finish("/github/login", code, started.state(), started.cookie(), null);
    }

    private ResultActions signup(String signupToken, String name) throws Exception {
        return mockMvc.perform(json(BASE + "/signup", "{\"signupToken\":\"" + signupToken + "\",\"nickname\":\"" + name + "\"}"));
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    /** 구글로 처음 와서 가입까지 마친 회원의 Bearer 헤더 */
    private String joinWithGoogle() throws Exception {
        String token = read(google("g-" + id, email, true).andExpect(jsonPath("$.code").value("a030")), "$.data.signupToken");
        return "Bearer " + read(signup(token, nickname).andExpect(status().isCreated()), "$.data.accessToken");
    }

    private User saveUser(boolean verified) {
        User user = userRepository.saveAndFlush(User.builder().email(email).nickname(nickname)
                .password(passwordEncoder.encode(PASSWORD)).roles(Set.of(Role.USER)).emailVerified(verified).build());
        created.add(user.getId());
        return user;
    }

    private User onlyUser() {
        return userRepository.findById(userRepository.findIdByEmail(email).orElseThrow().getId()).orElseThrow();
    }

    @Test
    @DisplayName("시작하면 PKCE·state가 담긴 제공자 주소와, 같은 state의 HttpOnly·Secure·Strict 쿠키를 준다")
    void start_urlAndCookie() throws Exception {
        Started started = start("/google/start", null);

        assertThat(started.params()).containsEntry("response_type", "code").containsEntry("client_id", "fake-id")
                .containsEntry("redirect_uri", "https://front.test/oauth/callback/google").containsEntry("scope", "openid email")
                .containsEntry("code_challenge_method", "S256").containsKey("code_challenge");
        assertThat(started.cookie().getValue()).isEqualTo(started.state());
        assertThat(started.cookie().isHttpOnly()).isTrue();
        assertThat(started.cookie().getSecure()).isTrue();
        assertThat(started.cookie().getPath()).isEqualTo(BASE);
        assertThat(started.cookie().getAttribute("SameSite")).isEqualTo("Strict");
    }

    @Test
    @DisplayName("처음 온 사람은 가입 토큰을 받고, 닉네임을 정하면 이메일이 인증된 비밀번호 없는 회원으로 로그인된다")
    void newUser_signsUp() throws Exception {
        String token = read(google("g-" + id, email, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("a030"))
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(jsonPath("$.data.email").value(email)), "$.data.signupToken");
        assertThat(userRepository.findIdByEmail(email)).isEmpty();

        ResultActions joined = signup(token, nickname)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("a031"))
                .andExpect(cookie().exists("refreshToken"));

        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + read(joined, "$.data.accessToken")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.emailVerified").value(true))
                .andExpect(jsonPath("$.data.hasPassword").value(false));
        google("g-" + id, email, true).andExpect(jsonPath("$.code").value("a000")).andExpect(cookie().exists("refreshToken"));
    }

    @Test
    @DisplayName("닉네임이 겹치거나 쓸 수 없으면 같은 가입 토큰으로 다시 시도할 수 있다")
    void signup_nicknameRetry() throws Exception {
        String other = "o" + id;
        created.add(userRepository.saveAndFlush(User.builder().email(id + "@other.test").nickname(other).password("x")
                .roles(Set.of(Role.USER)).build()).getId());
        String token = read(google("g-" + id, email, true), "$.data.signupToken");

        signup(token, other).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("u012"));
        signup(token, "관리자1").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("u018"));
        signup(token, nickname).andExpect(status().isCreated());
        signup(token, "z" + id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("u008"));
    }

    @Test
    @DisplayName("가입 토큰은 Access Token으로 쓸 수 없고, Access Token은 가입 토큰으로 쓸 수 없다")
    void tokensAreNotInterchangeable() throws Exception {
        String signupToken = read(google("g-" + id, email, true), "$.data.signupToken");
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + signupToken)).andExpect(status().isUnauthorized());

        User user = saveUser(true);
        signup(jwtUtil.createAccessToken(user.getId(), user.getTokenVersion()), nickname)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a035"));
        signup("not-a-jwt", nickname).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a035"));
    }

    @Test
    @DisplayName("같은 이메일을 인증한 회원이 있으면 그 회원에 연결해 로그인하고, 비밀번호 로그인도 그대로 된다")
    void verifiedExistingUser_isLinked() throws Exception {
        User user = saveUser(true);

        String token = read(github(4242, "[{\"email\":\"old@social.test\",\"primary\":false,\"verified\":true},{\"email\":\""
                + email.toUpperCase() + "\",\"primary\":true,\"verified\":true}]")
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("a000")), "$.data.accessToken");

        assertThat(jwtUtil.parseAccessToken(token).userId()).isEqualTo(user.getId());
        assertThat(socialAccountRepository.existsByProviderAndProviderUserIdAndUserId(OAuthProvider.GITHUB, "4242", user.getId())).isTrue();
        mockMvc.perform(get(BASE + "/accounts").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data[0]").value("GITHUB")).andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(json("/api/v1/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("같은 이메일의 회원이 이메일을 인증하지 않았으면 연결하지 않고 409(a034)다(남이 먼저 만들어 둔 계정일 수 있음)")
    void unverifiedExistingUser_isNotLinked() throws Exception {
        saveUser(false);

        google("g-" + id, email, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("a034"))
                .andExpect(cookie().doesNotExist("refreshToken"));

        assertThat(socialAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "g-" + id)).isEmpty();
        assertThat(onlyUser().isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("제공자가 이메일을 확인하지 않았으면 인증된 회원이 있어도 연결하지 않고 400(a033)이다")
    void providerUnverifiedEmail_isRejected() throws Exception {
        saveUser(true);

        google("g-" + id, email, false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a033"));
        github(1, "[{\"email\":\"" + email + "\",\"primary\":true,\"verified\":false}]")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a033"));

        assertThat(socialAccountRepository.count()).isZero();
    }

    @Test
    @DisplayName("악센트만 다른 이메일은 다른 사람이므로 기존 회원에 연결하지 않는다")
    void accentVariant_isNotLinked() throws Exception {
        saveUser(true);

        google("g-" + id, email.replace("social", "sóciál"), true)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("u008"));

        assertThat(socialAccountRepository.count()).isZero();
    }

    @Test
    @DisplayName("연결된 뒤에는 이메일이 바뀌어도 회원 번호로 같은 회원에 로그인한다")
    void linkedUser_isFoundByProviderId() throws Exception {
        joinWithGoogle();

        String token = read(google("g-" + id, "changed-" + email, true).andExpect(jsonPath("$.code").value("a000")), "$.data.accessToken");

        assertThat(jwtUtil.parseAccessToken(token).userId()).isEqualTo(onlyUser().getId());
    }

    /** 메일로 받은 링크로 비밀번호를 재설정한다(메일 발송은 PasswordResetFlowDbTest가 확인) */
    private void resetPassword(User user) throws Exception {
        String token = mailTokenRepository.issuePasswordReset(user.getId(), user.getTokenVersion(), user.getEmail(), Duration.ofMinutes(1));
        mockMvc.perform(json("/api/v1/auth/password-reset/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("남이 이메일을 내 주소로 바꿔 둔 계정을 재설정으로 되찾으면, 그 사람의 구글 계정으로는 더 들어올 수 없다")
    void reclaimedByReset_oldProviderCannotLogin() throws Exception {
        joinWithGoogle();
        User user = onlyUser();
        created.add(user.getId());
        String victimEmail = "v-" + email;
        user.changeAccount(victimEmail);
        user = userRepository.saveAndFlush(user);

        resetPassword(user);

        google("g-" + id, email, true).andExpect(jsonPath("$.code").value("a030")).andExpect(cookie().doesNotExist("refreshToken"));
        String token = read(google("victim-" + id, victimEmail, true).andExpect(jsonPath("$.code").value("a000")), "$.data.accessToken");
        assertThat(jwtUtil.parseAccessToken(token).userId()).isEqualTo(user.getId());
    }

    @Test
    @DisplayName("구글로 가입한 회원이 재설정 메일로 비밀번호를 정해도, 같은 구글 계정으로 같은 회원에 로그인한다")
    void resetByOwner_relinksOnNextLogin() throws Exception {
        joinWithGoogle();
        Long userId = onlyUser().getId();

        resetPassword(onlyUser());

        String token = read(google("g-" + id, email, true).andExpect(jsonPath("$.code").value("a000")), "$.data.accessToken");
        assertThat(jwtUtil.parseAccessToken(token).userId()).isEqualTo(userId);
        assertThat(socialAccountRepository.findAllByUserIdOrderByIdAsc(userId)).hasSize(1);
    }

    @Test
    @DisplayName("쿠키가 없거나 다른 브라우저의 쿠키면 400(a032)이고, 시작한 브라우저는 그대로 끝낼 수 있다")
    void stateCookieMismatch() throws Exception {
        Started mine = start("/google/start", null);
        Started attacker = start("/google/start", null);
        String code = SERVER.approve(mine.params(), googleUser("g-" + id, email, true), null);

        finish("/google/login", code, mine.state(), null, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a032"));
        finish("/google/login", code, mine.state(), attacker.cookie(), null).andExpect(jsonPath("$.code").value("a032"));
        finish("/google/login", code, mine.state(), mine.cookie(), null).andExpect(jsonPath("$.code").value("a030"));
    }

    @Test
    @DisplayName("state는 한 번만 쓸 수 있고, 다른 제공자나 만들어 낸 state는 400(a032)이다")
    void stateReplayAndForgery() throws Exception {
        Started started = start("/google/start", null);
        String code = SERVER.approve(started.params(), googleUser("g-" + id, email, true), null);
        finish("/google/login", code, started.state(), started.cookie(), null).andExpect(status().isOk());
        finish("/google/login", code, started.state(), started.cookie(), null).andExpect(jsonPath("$.code").value("a032"));

        Started other = start("/google/start", null);
        finish("/github/login", "c", other.state(), other.cookie(), null).andExpect(jsonPath("$.code").value("a032"));
        finish("/google/login", "c", "made-up", new Cookie("oauthState", "made-up"), null).andExpect(jsonPath("$.code").value("a032"));
    }

    @Test
    @DisplayName("다른 요청에서 받은 코드를 섞으면 PKCE가 맞지 않아 400(a032)이다")
    void codeFromAnotherRequest_isRejected() throws Exception {
        Started victim = start("/github/start", null);
        Started mine = start("/github/start", null);
        String stolen = SERVER.approve(victim.params(), "{\"id\":7}", "[]");

        finish("/github/login", stolen, mine.state(), mine.cookie(), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a032"));
    }

    @Test
    @DisplayName("제공자가 오류를 내면 503(a036)이고 Redis에 state가 남지 않는다")
    void providerDown_503() throws Exception {
        Started started = start("/google/start", null);
        String code = SERVER.approve(started.params(), googleUser("g-" + id, email, true), null);
        SERVER.broken = true;

        finish("/google/login", code, started.state(), started.cookie(), null)
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("a036"));
        SERVER.broken = false;
        finish("/google/login", code, started.state(), started.cookie(), null).andExpect(jsonPath("$.code").value("a032"));
    }

    @Test
    @DisplayName("같은 IP의 시작 요청이 한도를 넘으면 429(a037)이다")
    void startRateLimit() throws Exception {
        for (int i = 0; i < 5; i++) {
            start("/google/start", null);
        }
        mockMvc.perform(json(BASE + "/github/start", "{}"))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("a037"));
    }

    @Test
    @DisplayName("비밀번호가 없는 회원은 비밀번호로 로그인할 수 없고(401 a001), 현재 비밀번호를 묻는 기능은 400(u019)이다")
    void passwordlessUser() throws Exception {
        String bearer = joinWithGoogle();
        Long userId = onlyUser().getId();

        mockMvc.perform(json("/api/v1/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("a001"));
        mockMvc.perform(patch("/api/v1/users/" + userId + "/password").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"x\",\"newPassword\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("u019"));
        mockMvc.perform(delete("/api/v1/users/" + userId).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("u019"));
    }

    @Test
    @DisplayName("연결된 구글 계정으로 확인하면 탈퇴되고 연결이 지워지며, 같은 계정으로 다시 가입할 수 있다")
    void withdraw_thenRejoin() throws Exception {
        String bearer = joinWithGoogle();
        Long userId = onlyUser().getId();
        created.add(userId);
        Started started = start("/google/withdraw/start", bearer);
        String code = SERVER.approve(started.params(), googleUser("g-" + id, email, true), null);

        finish("/google/withdraw", code, started.state(), started.cookie(), bearer)
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("u006"));

        assertThat(userRepository.findById(userId).orElseThrow().isDeleted()).isTrue();
        assertThat(socialAccountRepository.findAllByUserIdOrderByIdAsc(userId)).isEmpty();
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", bearer)).andExpect(status().isUnauthorized());
        google("g-" + id, email, true).andExpect(jsonPath("$.code").value("a030"));
    }

    @Test
    @DisplayName("연결되지 않은 구글 계정(403 a038)이나 로그인용 state(400 a032)로는 탈퇴할 수 없고, 탈퇴용 state로는 로그인할 수 없다")
    void withdraw_rejected() throws Exception {
        String bearer = joinWithGoogle();

        Started other = start("/google/withdraw/start", bearer);
        String otherCode = SERVER.approve(other.params(), googleUser("someone-else", "else-" + email, true), null);
        finish("/google/withdraw", otherCode, other.state(), other.cookie(), bearer)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("a038"));

        Started login = start("/google/start", null);
        String loginCode = SERVER.approve(login.params(), googleUser("g-" + id, email, true), null);
        finish("/google/withdraw", loginCode, login.state(), login.cookie(), bearer).andExpect(jsonPath("$.code").value("a032"));

        Started withdraw = start("/google/withdraw/start", bearer);
        finish("/google/login", "c", withdraw.state(), withdraw.cookie(), null).andExpect(jsonPath("$.code").value("a032"));

        assertThat(onlyUser().isDeleted()).isFalse();
    }

    @Test
    @DisplayName("Redis의 state 값과 키에는 state 원문이 없다")
    void redisHasNoRawState() throws Exception {
        Started started = start("/google/start", null);

        Set<String> keys = redisTemplate.keys("oauth:state:*");
        assertThat(keys).isNotEmpty().noneMatch(key -> key.contains(started.state()));
        assertThat(redisTemplate.opsForValue().multiGet(keys)).noneMatch(value -> value != null && value.contains(started.state()));
    }
}
