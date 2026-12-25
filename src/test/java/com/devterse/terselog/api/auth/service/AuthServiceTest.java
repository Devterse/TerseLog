package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtProperties;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RotatedToken;
import com.devterse.terselog.api.auth.dto.request.LoginRequest;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    static final String IP = "1.2.3.4";
    static final Duration ABSOLUTE_MAX = Duration.ofDays(30);
    static final Duration GRACE = Duration.ofSeconds(10);

    @Mock JwtUtil jwtUtil;
    JwtProperties jwtProperties;
    @Mock CustomUserDetailsService customUserDetailsService;
    @Mock AuthenticationManager authenticationManager;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock AttemptLimitRepository loginAttemptRepository;
    @Mock UserRepository userRepository;
    @Mock SessionRevocationService sessionRevocationService;
    AuthService authService;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties(java.util.Base64.getEncoder().encodeToString(
                io.jsonwebtoken.Jwts.SIG.HS256.key().build().getEncoded()),
                Duration.ofMinutes(10), Duration.ofDays(7), ABSOLUTE_MAX, GRACE);
        authService = new AuthService(jwtUtil, jwtProperties, customUserDetailsService, authenticationManager,
                refreshTokenRepository, loginAttemptRepository, userRepository, sessionRevocationService);
    }

    private CustomUserDetails user(int tokenVersion) {
        return new CustomUserDetails(1L, "alice", "enc",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), tokenVersion, true);
    }

    private CustomUserDetails unverifiedUser() {
        return new CustomUserDetails(1L, "alice", "enc",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), 0, false);
    }

    private static UserRepository.UserIdOnly idOnly(Long id) {
        return () -> id;
    }

    private void stubIssue() {
        given(refreshTokenRepository.issue(any(), any())).willReturn("new");
    }

    private static String sha256Hex(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant secondsAgo(Duration d) {
        return Instant.now().minus(d).truncatedTo(ChronoUnit.SECONDS);
    }

    private static void assertCode(Throwable e, AuthCode code) {
        assertThat(e).isInstanceOfSatisfying(AuthException.class, ex -> {
            assertThat(ex.getCodeData()).isEqualTo(code);
            assertThat(ex.getCodeData().getHttpStatus()).isEqualTo(code.getHttpStatus());
        });
    }

    @Test
    @DisplayName("로그인은 principal의 tokenVersion으로 발급하고 Refresh 쿠키 하나를 발급한다")
    void login_usesPrincipal() {
        CustomUserDetails principal = user(4);
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(loginAttemptRepository.tryAttempt(anyString())).willReturn(true);
        given(authenticationManager.authenticate(any()))
                .willReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        given(jwtUtil.createAccessToken(eq(1L), eq("alice"), eq(Set.of("USER")), eq(4))).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = authService.login(new LoginRequest("alice", "pw"), IP, response);

        assertThat(result).isNotNull();
        ArgumentCaptor<RefreshTokenOwner> owner = ArgumentCaptor.forClass(RefreshTokenOwner.class);
        verify(refreshTokenRepository).issue(owner.capture(), eq(Duration.ofDays(7)));
        assertThat(owner.getValue().userId()).isEqualTo(1L);
        assertThat(owner.getValue().tokenVersion()).isEqualTo(4);
        assertThat(owner.getValue().sessionStartedAt()).isBetween(Instant.now().minusSeconds(5), Instant.now().plusSeconds(5));
        verifyNoInteractions(customUserDetailsService);
        List<String> cookies = response.getHeaders("Set-Cookie");
        assertThat(cookies).hasSize(1);
        assertThat(cookies.get(0)).contains("refreshToken=new").contains("Path=/api/v1/auth").contains("HttpOnly").contains("Secure").contains("Max-Age=604800");
    }

    @Test
    @DisplayName("회원이 있으면 id+IP 키로 시도를 세고, 성공하면 회원 키 초기화와 IP 시도 되돌리기를 한다")
    void login_existingUser_usesIdKey_resetsAndUndoesIp() {
        CustomUserDetails principal = user(0);
        String key = "login:fail:user:1:ip:" + IP;
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername("alice")).willReturn(Optional.of(idOnly(1L)));
        given(loginAttemptRepository.tryAttempt(key)).willReturn(true);
        given(authenticationManager.authenticate(any()))
                .willReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        given(jwtUtil.createAccessToken(anyLong(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();

        authService.login(new LoginRequest("alice", "pw"), IP, new MockHttpServletResponse());

        verify(loginAttemptRepository).reset(key);
        verify(loginAttemptRepository).undoIpAttempt(IP);
    }

    @Test
    @DisplayName("비밀번호가 맞아도 이메일을 인증하지 않았으면 a022(403)이고 토큰을 발급하지 않는다(시도 기록은 성공처럼 정리)")
    void login_emailNotVerified() {
        CustomUserDetails principal = unverifiedUser();
        String key = "login:fail:user:1:ip:" + IP;
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername("alice")).willReturn(Optional.of(idOnly(1L)));
        given(loginAttemptRepository.tryAttempt(key)).willReturn(true);
        given(authenticationManager.authenticate(any()))
                .willReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "pw"), IP, response))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(com.devterse.terselog.api.auth.constants.AuthCode.EMAIL_NOT_VERIFIED));

        verify(loginAttemptRepository).reset(key);
        verify(loginAttemptRepository).undoIpAttempt(IP);
        verifyNoInteractions(jwtUtil, refreshTokenRepository);
        verify(userRepository, never()).findById(any());
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("회원이 없으면 정규화한 입력값+IP 키로 세고, 인증 실패 시 초기화·IP 되돌리기를 하지 않는다")
    void login_unknownUser_usesNameKey() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername(" Ghost ")).willReturn(Optional.empty());
        given(loginAttemptRepository.tryAttempt("login:fail:name:ghost:ip:" + IP)).willReturn(true);
        given(authenticationManager.authenticate(any())).willThrow(new BadCredentialsException("x"));

        assertThatThrownBy(() -> authService.login(new LoginRequest(" Ghost ", "bad"), IP, new MockHttpServletResponse()))
                .isInstanceOf(BadCredentialsException.class);

        verify(loginAttemptRepository, never()).reset(any());
        verify(loginAttemptRepository, never()).undoIpAttempt(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("비밀번호가 틀리면 같은 예외를 그대로 던지고 초기화·IP 되돌리기를 하지 않는다")
    void login_badCredentials() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername("alice")).willReturn(Optional.of(idOnly(1L)));
        given(loginAttemptRepository.tryAttempt("login:fail:user:1:ip:" + IP)).willReturn(true);
        given(authenticationManager.authenticate(any())).willThrow(new BadCredentialsException("x"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "bad"), IP, new MockHttpServletResponse()))
                .isInstanceOf(BadCredentialsException.class);

        verify(loginAttemptRepository, never()).reset(any());
        verify(loginAttemptRepository, never()).undoIpAttempt(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("회원 키가 잠겼으면 인증을 시도하지 않고 LOGIN_LOCKED(429)로 거부하며, 비교하지 않은 시도는 IP 합계에서 되돌린다")
    void login_userKeyLocked() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername("alice")).willReturn(Optional.of(idOnly(1L)));
        given(loginAttemptRepository.tryAttempt("login:fail:user:1:ip:" + IP)).willReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "pw"), IP, new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.LOGIN_LOCKED));

        verifyNoInteractions(authenticationManager, refreshTokenRepository);
        verify(loginAttemptRepository, never()).reset(any());
        verify(loginAttemptRepository).undoIpAttempt(IP);
    }

    @Test
    @DisplayName("IP 한도를 넘으면 회원 키를 세지 않고 회원 조회·인증 없이 LOGIN_LOCKED(429)로 거부한다")
    void login_ipLocked_doesNotCountUserKey() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "pw"), IP, new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.LOGIN_LOCKED));

        verify(loginAttemptRepository, never()).tryAttempt(any());
        verify(loginAttemptRepository, never()).undoIpAttempt(any());
        verifyNoInteractions(userRepository, authenticationManager, refreshTokenRepository);
    }

    @Test
    @DisplayName("refresh는 토큰을 폐기 표시하고, 세션 시작을 유지한 새 owner를 저장하며 쿠키 maxAge는 TTL 초 단위다")
    void refresh_rotates() {
        Instant start = secondsAgo(Duration.ofDays(1));
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 5, start)));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(5));
        given(jwtUtil.createAccessToken(eq(1L), eq("alice"), eq(Set.of("USER")), eq(5))).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = authService.refreshAccessToken("old", response);

        assertThat(result).isNotNull();
        verify(refreshTokenRepository).issue(new RefreshTokenOwner(1L, 5, start), Duration.ofDays(7));
        verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(Instant.class), eq(Duration.ofDays(7)));
        assertThat(response.getHeaders("Set-Cookie")).hasSize(1);
        assertThat(response.getHeaders("Set-Cookie").get(0)).contains("refreshToken=new").contains("Max-Age=604800");
    }

    @Test
    @DisplayName("절대 만료까지 남은 시간이 Refresh TTL보다 짧으면 토큰 TTL과 쿠키 Max-Age를 그 시간 이하로 줄인다")
    void refresh_ttlCappedByAbsoluteExpiry() {
        Instant start = secondsAgo(ABSOLUTE_MAX.minusHours(1));
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 0, start)));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.refreshAccessToken("old", response);

        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(refreshTokenRepository).issue(eq(new RefreshTokenOwner(1L, 0, start)), ttl.capture());
        assertThat(ttl.getValue()).isPositive().isLessThanOrEqualTo(Duration.ofHours(1));
        String cookie = response.getHeaders("Set-Cookie").get(0);
        long maxAge = Long.parseLong(cookie.replaceAll(".*Max-Age=(\\d+).*", "$1"));
        assertThat(maxAge).isPositive().isLessThanOrEqualTo(3600L);
    }

    @Test
    @DisplayName("세션 시작 후 절대 만료가 지났으면 REFRESH_TOKEN_INVALID(401)이고 새 토큰을 저장하지 않는다")
    void refresh_absoluteExpired() {
        Instant start = secondsAgo(ABSOLUTE_MAX.plusSeconds(1));
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 0, start)));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));

        verify(refreshTokenRepository, never()).issue(any(), any());
        verify(jwtUtil, never()).createAccessToken(any(), any(), any(), anyInt());
        InOrder order = inOrder(refreshTokenRepository);
        order.verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(), any());
        order.verify(refreshTokenRepository).deleteRotated("old");
    }

    @Test
    @DisplayName("refresh owner 버전 0, DB 버전 1이면 REFRESH_TOKEN_INVALID(401)이고 저장하지 않는다")
    void refresh_versionMismatch() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any()))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(1));

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));
        verify(refreshTokenRepository, never()).issue(any(), any());
        verify(jwtUtil, never()).createAccessToken(any(), any(), any(), anyInt());
                InOrder order = inOrder(refreshTokenRepository);
        order.verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(), any());
        order.verify(refreshTokenRepository).deleteRotated("old");
    }

    @Test
    @DisplayName("refresh 중 회원이 없으면(UserException) REFRESH_TOKEN_INVALID(401)이고 저장하지 않는다")
    void refresh_userGone_401() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any()))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willThrow(com.devterse.terselog.api.user.exception.UserException.notFound());

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));
        verify(refreshTokenRepository, never()).issue(any(), any());
        verify(jwtUtil, never()).createAccessToken(any(), any(), any(), anyInt());
                InOrder order = inOrder(refreshTokenRepository);
        order.verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(), any());
        order.verify(refreshTokenRepository).deleteRotated("old");
    }

    @Test
    @DisplayName("검증·발급에 성공하면 폐기 표시를 지우지 않는다")
    void refresh_success_keepsRotatedMark() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();

        authService.refreshAccessToken("old", new MockHttpServletResponse());

        verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(), any());
        verify(refreshTokenRepository, never()).deleteRotated(any());
    }

    @Test
    @DisplayName("새 토큰 발급(issue)에서 예외가 나면 폐기 표시를 지우고 같은 예외를 다시 던진다")
    void refresh_saveFails_clearsMarkAndRethrows() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        RuntimeException redisDown = new RuntimeException("redis down");
        doThrow(redisDown).when(refreshTokenRepository).issue(any(), any());

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .isSameAs(redisDown);

        InOrder order = inOrder(refreshTokenRepository);
        order.verify(refreshTokenRepository).rotateAndGetOwner(eq("old"), any(), any());
        order.verify(refreshTokenRepository).deleteRotated("old");
    }

    @Test
    @DisplayName("폐기 표시 삭제가 예외를 던져도 원래 401(a007)이 그대로 응답된다")
    void refresh_deleteRotatedFails_keepsOriginal401() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any()))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(1));
        doThrow(new RuntimeException("redis down")).when(refreshTokenRepository).deleteRotated("old");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> authService.refreshAccessToken("old", response))
                .satisfies(e -> {
                    assertCode(e, AuthCode.REFRESH_TOKEN_INVALID);
                    assertThat(((AuthException) e).getCodeData().getCode()).isEqualTo("a007");
                });
        assertThat(response.getHeaders("Set-Cookie")).hasSize(1);
    }

    @Test
    @DisplayName("폐기 표시를 남긴 뒤 회원 Set 제거가 Redis 오류로 실패해도 로테이션은 성공하고 새 토큰을 발급한다")
    void refresh_sremFails_stillRotates() {
        org.springframework.data.redis.core.StringRedisTemplate template = mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        org.springframework.data.redis.core.SetOperations<String, String> setOps = mock(org.springframework.data.redis.core.SetOperations.class);
        org.springframework.data.redis.core.ValueOperations<String, String> valueOps = mock(org.springframework.data.redis.core.ValueOperations.class);
        given(template.opsForSet()).willReturn(setOps);
        given(template.opsForValue()).willReturn(valueOps);
        given(template.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willAnswer(inv -> {
                    var script = (org.springframework.data.redis.core.script.RedisScript<?>) inv.getArgument(0);
                    return script.getResultType() == String.class ? "1:0:" + Instant.now().getEpochSecond() : 0L;
                });
        given(setOps.remove("refresh:user:1", sha256Hex("old"))).willThrow(new RedisConnectionFailureException("down"));
        RefreshTokenRepository realRepository = new RefreshTokenRepository(template);
        AuthService service = new AuthService(jwtUtil, jwtProperties, customUserDetailsService, authenticationManager,
                realRepository, loginAttemptRepository, userRepository, sessionRevocationService);
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = service.refreshAccessToken("old", response);

        assertThat(result).isNotNull();
        String cookie = response.getHeaders("Set-Cookie").get(0);
        assertThat(cookie).contains("refreshToken=").doesNotContain("refreshToken=old");
        verify(template, never()).delete(anyString());
    }

    @Test
    @DisplayName("로테이션 스크립트 호출이 Redis 오류로 실패하면 남았을 수 있는 폐기 표시를 지우고 요청은 실패한다")
    void refresh_rotateScriptFails_clearsMarkAndFails() {
        RedisConnectionFailureException failure = new RedisConnectionFailureException("timeout");
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willThrow(failure);

        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> authService.refreshAccessToken("old", response)).isSameAs(failure);

        verify(refreshTokenRepository).deleteRotated("old");
        verify(refreshTokenRepository, never()).findRotated(any());
        verify(sessionRevocationService, never()).revokeAllSessionsOrDeleteRefresh(any());
    }

    @Test
    @DisplayName("폐기 직후(grace 안) 같은 토큰이 다시 오면 세션 시작을 유지한 새 토큰과 쿠키를 다시 발급하고, 폐기 표시와 세션은 그대로 둔다")
    void refresh_reuseWithinGrace_reissues() {
        Instant start = secondsAgo(Duration.ofDays(1));
        RefreshTokenOwner owner = new RefreshTokenOwner(1L, 5, start);
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("old"))
                .willReturn(Optional.of(new RotatedToken(owner, Instant.now().minusSeconds(1))));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(5));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(authService.refreshAccessToken("old", response)).isNotNull();

        verify(refreshTokenRepository).issue(owner, Duration.ofDays(7));
        assertThat(response.getHeaders("Set-Cookie")).singleElement().asString().contains("refreshToken=new");
        verify(refreshTokenRepository, never()).deleteRotated(any());
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("grace 안이라도 로그아웃한 세션이면 a007이고 발급하지 않으며 쿠키를 지우지 않는다")
    void refresh_reuseWithinGrace_afterLogout() {
        RefreshTokenOwner owner = new RefreshTokenOwner(1L, 0, secondsAgo(Duration.ofHours(1)));
        given(refreshTokenRepository.isSessionEnded(owner)).willReturn(true);

        assertGraceRejected(owner);

        verifyNoInteractions(customUserDetailsService);
    }

    @Test
    @DisplayName("grace 안이라도 버전이 다르면(비밀번호 변경·모든 기기 로그아웃) a007이고 발급하지 않는다")
    void refresh_reuseWithinGrace_versionMismatch() {
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(1));

        assertGraceRejected(new RefreshTokenOwner(1L, 0, secondsAgo(Duration.ofHours(1))));
    }

    @Test
    @DisplayName("grace 안이라도 절대 만료가 지났으면 a007이고 발급하지 않는다")
    void refresh_reuseWithinGrace_absoluteExpired() {
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));

        assertGraceRejected(new RefreshTokenOwner(1L, 0, secondsAgo(ABSOLUTE_MAX.plusSeconds(1))));
    }

    private void assertGraceRejected(RefreshTokenOwner owner) {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("old")).willReturn(Optional.of(new RotatedToken(owner, Instant.now())));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> authService.refreshAccessToken("old", response))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));

        verify(refreshTokenRepository, never()).issue(any(), any());
        verify(refreshTokenRepository, never()).deleteRotated(any());
        verifyNoInteractions(sessionRevocationService);
        assertThat(response.getHeaders("Set-Cookie")).as("다른 요청이 심은 새 쿠키를 지우지 않는다").isEmpty();
    }

    @Test
    @DisplayName("grace가 지난 뒤 폐기된 토큰이 다시 오면 탈취로 보고 일괄 삭제 후 a015(401)로 응답한다")
    void refresh_reuseAfterGrace() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("old"))
                .willReturn(Optional.of(new RotatedToken(new RefreshTokenOwner(1L, 0, Instant.now()), Instant.now().minus(GRACE).minusSeconds(1))));

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .satisfies(e -> {
                    assertCode(e, AuthCode.REFRESH_TOKEN_REUSED);
                    assertThat(((AuthException) e).getCodeData().getCode()).isEqualTo("a015");
                });

        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
        verify(refreshTokenRepository, never()).deleteAllByUserId(any());
        verify(refreshTokenRepository, never()).issue(any(), any());
    }

    @Test
    @DisplayName("refresh가 401(a007·a015·버전 불일치·절대 만료)이면 쓸 수 없는 쿠키를 삭제한다")
    void refresh_401_clearsCookies() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("none"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("none")).willReturn(Optional.empty());
        given(refreshTokenRepository.rotateAndGetOwner(eq("old-version"), any(), any()))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(refreshTokenRepository.rotateAndGetOwner(eq("expired"), any(), any()))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 1, secondsAgo(ABSOLUTE_MAX.plusDays(1)))));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(1));
        given(refreshTokenRepository.rotateAndGetOwner(eq("reused"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("reused"))
                .willReturn(Optional.of(new RotatedToken(new RefreshTokenOwner(1L, 0, Instant.now()), Instant.now().minus(GRACE).minusSeconds(1))));

        for (String token : new String[]{null, "none", "old-version", "expired", "reused"}) {
            MockHttpServletResponse response = new MockHttpServletResponse();

            assertThatThrownBy(() -> authService.refreshAccessToken(token, response)).isInstanceOf(AuthException.class);

            List<String> cookies = response.getHeaders("Set-Cookie");
            assertThat(cookies).as("token=%s", token).hasSize(1);
            assertThat(cookies.get(0)).contains("refreshToken=;").contains("Path=/api/v1/auth").contains("Max-Age=0");
        }
    }

    @Test
    @DisplayName("refresh가 성공하면 삭제 쿠키가 아니라 새 쿠키(첫 번째)가 발급된다")
    void refresh_success_doesNotClearNewCookie() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("old"), any(), any())).willReturn(Optional.of(new RefreshTokenOwner(1L, 0, Instant.now())));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.refreshAccessToken("old", response);

        assertThat(response.getHeaders("Set-Cookie").get(0)).contains("refreshToken=new").doesNotContain("Max-Age=0");
    }

    @Test
    @DisplayName("폐기 표시도 없는 모르는 토큰은 a007이고 일괄 삭제하지 않는다")
    void refresh_unknownToken() {
        given(refreshTokenRepository.rotateAndGetOwner(eq("bad"), any(), any())).willReturn(Optional.empty());
        given(refreshTokenRepository.findRotated("bad")).willReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refreshAccessToken("bad", new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));
        verifyNoInteractions(customUserDetailsService);
        verify(refreshTokenRepository, never()).deleteAllByUserId(any());
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("refresh 토큰이 null이면 저장소를 조회하지 않고 REFRESH_TOKEN_INVALID")
    void refresh_null() {
        assertThatThrownBy(() -> authService.refreshAccessToken(null, new MockHttpServletResponse()))
                .satisfies(e -> assertCode(e, AuthCode.REFRESH_TOKEN_INVALID));
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("logout은 토큰을 폐기하고 세션을 grace 동안 끝난 것으로 표시하며(재사용 표시는 없음), 쿠키를 삭제한다")
    void logout() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.logout("tok", response);

        verify(refreshTokenRepository).endSession("tok", GRACE);
        verify(refreshTokenRepository, never()).rotateAndGetOwner(any(), any(), any());
        List<String> cookies = response.getHeaders("Set-Cookie");
        assertThat(cookies).hasSize(1);
        assertThat(cookies.get(0)).contains("Path=/api/v1/auth").contains("Max-Age=0");
    }

    @Test
    @DisplayName("logout에 토큰이 없어도 쿠키는 삭제된다")
    void logout_noToken() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.logout(null, response);

        verifyNoInteractions(refreshTokenRepository);
        assertThat(response.getHeaders("Set-Cookie")).hasSize(1).allSatisfy(c -> assertThat(c).contains("Max-Age=0"));
    }

    @Test
    @DisplayName("logoutAll은 로그인 회원의 모든 세션을 무효화하고 이 기기의 Refresh 쿠키를 지운다")
    void logoutAll() {
        com.devterse.terselog.support.TestAuth.login(7L, com.devterse.terselog.api.user.constants.Role.USER);
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            authService.logoutAll(response);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }

        verify(sessionRevocationService).revokeAllSessions(7L);
        assertThat(response.getHeaders("Set-Cookie")).hasSize(1)
                .allSatisfy(c -> assertThat(c).contains("Path=/api/v1/auth").contains("Max-Age=0"));
    }

    // ---- Redis 장애: 로그인 잠금은 fail-closed ----

    @Test
    @DisplayName("Redis 장애로 IP 시도를 못 세면 로그인은 실패하고 비밀번호 검증·토큰 발급을 하지 않는다")
    void login_redisDown_ipAttempt_failsClosed() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willThrow(new RedisConnectionFailureException("down"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "pw"), IP, response))
                .isInstanceOf(RedisConnectionFailureException.class);

        verifyNoInteractions(authenticationManager, jwtUtil, refreshTokenRepository);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("Redis 장애로 회원 시도를 못 세면 로그인은 실패하고 비밀번호 검증·토큰 발급을 하지 않는다")
    void login_redisDown_userAttempt_failsClosed() {
        given(loginAttemptRepository.tryIpAttempt(IP)).willReturn(true);
        given(userRepository.findIdByUsername("alice")).willReturn(Optional.of(idOnly(1L)));
        given(loginAttemptRepository.tryAttempt(anyString())).willThrow(new RedisConnectionFailureException("down"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "pw"), IP, response))
                .isInstanceOf(RedisConnectionFailureException.class);

        verifyNoInteractions(authenticationManager, jwtUtil, refreshTokenRepository);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }
}
