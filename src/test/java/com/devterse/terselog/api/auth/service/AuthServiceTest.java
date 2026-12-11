package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.auth.dto.request.AuthRequest;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock JwtUtil jwtUtil;
    @Mock CustomUserDetailsService customUserDetailsService;
    @Mock AuthenticationManager authenticationManager;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock LoginAttemptRepository loginAttemptRepository;
    @Mock UserRepository userRepository;
    @InjectMocks AuthService authService;

    private User registered(Long id) {
        User u = User.builder().username("alice").email("a@a.com").password("pw").build();
        org.springframework.test.util.ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    private CustomUserDetails user(int tokenVersion) {
        return new CustomUserDetails(1L, "alice", "enc",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), tokenVersion);
    }

    private void stubIssue() {
        given(jwtUtil.createRefreshToken()).willReturn("new");
        given(jwtUtil.getRefreshTtl()).willReturn(Duration.ofDays(7));
    }

    @Test
    @DisplayName("로그인은 principal의 tokenVersion으로 발급하고 다른 조회는 하지 않는다")
    void login_usesPrincipal() {
        CustomUserDetails principal = user(4);
        given(authenticationManager.authenticate(any()))
                .willReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        given(jwtUtil.createAccessToken(eq(1L), eq("alice"), eq(Set.of("USER")), eq(4))).willReturn("access");
        stubIssue();
        given(loginAttemptRepository.tryAttempt(anyString())).willReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AuthRequest request = new AuthRequest("alice", "pw");

        var result = authService.login(request, response);

        assertThat(result).isNotNull();
        verify(refreshTokenRepository).save("new", new RefreshTokenOwner(1L, 4), Duration.ofDays(7));
        verifyNoInteractions(customUserDetailsService);
        assertThat(response.getHeader("Set-Cookie")).contains("refreshToken=new");
    }

    @Test
    @DisplayName("회원이 있으면 id 키로 시도를 세고, 성공하면 같은 키를 초기화한다")
    void login_existingUser_usesIdKey_andResets() {
        CustomUserDetails principal = user(0);
        given(userRepository.findByUsername("alice")).willReturn(Optional.of(registered(1L)));
        given(loginAttemptRepository.tryAttempt("login:fail:user:1")).willReturn(true);
        given(authenticationManager.authenticate(any()))
                .willReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        given(jwtUtil.createAccessToken(anyLong(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();

        authService.login(new AuthRequest("alice", "pw"), new MockHttpServletResponse());

        verify(loginAttemptRepository).reset("login:fail:user:1");
    }

    @Test
    @DisplayName("회원이 없으면 정규화한 입력값 키로 시도를 세고, 인증 실패 시 초기화하지 않는다")
    void login_unknownUser_usesNameKey() {
        given(userRepository.findByUsername(" Ghost ")).willReturn(Optional.empty());
        given(loginAttemptRepository.tryAttempt("login:fail:name:ghost")).willReturn(true);
        given(authenticationManager.authenticate(any())).willThrow(new BadCredentialsException("x"));

        assertThatThrownBy(() -> authService.login(new AuthRequest(" Ghost ", "bad"), new MockHttpServletResponse()))
                .isInstanceOf(BadCredentialsException.class);

        verify(loginAttemptRepository, never()).reset(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("비밀번호가 틀리면 같은 예외를 그대로 던지고 초기화하지 않는다")
    void login_badCredentials() {
        given(userRepository.findByUsername("alice")).willReturn(Optional.of(registered(1L)));
        given(loginAttemptRepository.tryAttempt("login:fail:user:1")).willReturn(true);
        given(authenticationManager.authenticate(any())).willThrow(new BadCredentialsException("x"));

        assertThatThrownBy(() -> authService.login(new AuthRequest("alice", "bad"), new MockHttpServletResponse()))
                .isInstanceOf(BadCredentialsException.class);

        verify(loginAttemptRepository, never()).reset(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("tryAttempt가 false면 인증을 시도하지 않고 LOGIN_LOCKED(429)로 거부한다")
    void login_locked() {
        given(userRepository.findByUsername("alice")).willReturn(Optional.of(registered(1L)));
        given(loginAttemptRepository.tryAttempt("login:fail:user:1")).willReturn(false);

        assertThatThrownBy(() -> authService.login(new AuthRequest("alice", "pw"), new MockHttpServletResponse()))
                .isInstanceOfSatisfying(AuthException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(AuthCode.LOGIN_LOCKED);
                    assertThat(e.getCodeData().getHttpStatus().value()).isEqualTo(429);
                });

        verifyNoInteractions(authenticationManager, refreshTokenRepository);
        verify(loginAttemptRepository, never()).reset(any());
    }

    @Test
    @DisplayName("refresh는 토큰을 폐기하고 같은 버전의 새 owner를 저장하며 쿠키 maxAge는 TTL 초 단위다")
    void refresh_rotates() {
        given(refreshTokenRepository.deleteAndGetOwner("old")).willReturn(Optional.of(new RefreshTokenOwner(1L, 5)));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(5));
        given(jwtUtil.createAccessToken(eq(1L), eq("alice"), eq(Set.of("USER")), eq(5))).willReturn("access");
        stubIssue();
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = authService.refreshAccessToken("old", response);

        assertThat(result).isNotNull();
        verify(refreshTokenRepository).save("new", new RefreshTokenOwner(1L, 5), Duration.ofDays(7));
        assertThat(response.getHeader("Set-Cookie")).contains("refreshToken=new").contains("Max-Age=604800");
    }

    @Test
    @DisplayName("refresh owner 버전 0, DB 버전 1이면 REFRESH_TOKEN_INVALID(401)이고 저장하지 않는다")
    void refresh_versionMismatch() {
        given(refreshTokenRepository.deleteAndGetOwner("old")).willReturn(Optional.of(new RefreshTokenOwner(1L, 0)));
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(1));

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .isInstanceOfSatisfying(AuthException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(AuthCode.REFRESH_TOKEN_INVALID);
                    assertThat(e.getCodeData().getHttpStatus().value()).isEqualTo(401);
                });
        verify(refreshTokenRepository, never()).save(anyString(), any(), any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("refresh 중 회원이 없으면(UserException) REFRESH_TOKEN_INVALID(401)이고 저장하지 않는다")
    void refresh_userGone_401() {
        given(refreshTokenRepository.deleteAndGetOwner("old")).willReturn(Optional.of(new RefreshTokenOwner(1L, 0)));
        given(customUserDetailsService.loadUserById(1L)).willThrow(com.devterse.terselog.api.user.exception.UserException.notFound());

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .isInstanceOfSatisfying(AuthException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(AuthCode.REFRESH_TOKEN_INVALID);
                    assertThat(e.getCodeData().getHttpStatus().value()).isEqualTo(401);
                });
        verify(refreshTokenRepository, never()).save(anyString(), any(), any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("같은 refresh 토큰으로 두 번 호출하면 두 번째는 REFRESH_TOKEN_INVALID")
    void refresh_secondCallFails() {
        given(refreshTokenRepository.deleteAndGetOwner("old"))
                .willReturn(Optional.of(new RefreshTokenOwner(1L, 0))).willReturn(Optional.empty());
        given(customUserDetailsService.loadUserById(1L)).willReturn(user(0));
        given(jwtUtil.createAccessToken(any(), anyString(), any(), anyInt())).willReturn("access");
        stubIssue();

        authService.refreshAccessToken("old", new MockHttpServletResponse());

        assertThatThrownBy(() -> authService.refreshAccessToken("old", new MockHttpServletResponse()))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.REFRESH_TOKEN_INVALID));
        verify(refreshTokenRepository, times(1)).save(anyString(), any(), any());
    }

    @Test
    @DisplayName("저장소에 없거나 형식이 틀린 토큰(empty)이면 REFRESH_TOKEN_INVALID이고 회원 조회를 하지 않는다")
    void refresh_unknownToken() {
        given(refreshTokenRepository.deleteAndGetOwner("bad")).willReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refreshAccessToken("bad", new MockHttpServletResponse()))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.REFRESH_TOKEN_INVALID));
        verifyNoInteractions(customUserDetailsService);
    }

    @Test
    @DisplayName("refresh 토큰이 null이면 저장소를 조회하지 않고 REFRESH_TOKEN_INVALID")
    void refresh_null() {
        assertThatThrownBy(() -> authService.refreshAccessToken(null, new MockHttpServletResponse()))
                .isInstanceOf(AuthException.class);
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("logout은 토큰을 폐기하고 쿠키를 삭제한다")
    void logout() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.logout("tok", response);

        verify(refreshTokenRepository).deleteAndGetOwner("tok");
        assertThat(response.getHeader("Set-Cookie")).contains("refreshToken=").contains("Max-Age=0");
    }

    @Test
    @DisplayName("logout에 토큰이 없어도 쿠키는 삭제된다")
    void logout_noToken() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        authService.logout(null, response);

        verifyNoInteractions(refreshTokenRepository);
        assertThat(response.getHeader("Set-Cookie")).contains("Max-Age=0");
    }
}
