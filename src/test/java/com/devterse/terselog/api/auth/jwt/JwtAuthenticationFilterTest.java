package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.support.JwtTestSupport;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock UserRepository userRepository;
    @Mock FilterChain chain;

    private final JwtUtil jwtUtil = JwtTestSupport.jwtUtil();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User user(Long id, String username) {
        return user(id, username, 0);
    }

    private User user(Long id, String username, int tokenVersion) {
        User u = User.builder().username(username).email(username + "@t.com").password("enc")
                .roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(u, "id", id);
        ReflectionTestUtils.setField(u, "tokenVersion", tokenVersion);
        return u;
    }

    private JwtAuthenticationFilter filter() {
        return new JwtAuthenticationFilter(jwtUtil, new CustomUserDetailsService(userRepository));
    }

    private MockHttpServletRequest requestWith(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    private Authentication run(String token) throws Exception {
        MockHttpServletRequest request = requestWith(token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter().doFilter(request, response, chain);
        verify(chain).doFilter(any(), any());
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    @DisplayName("토큰의 userId로 사용자를 조회해 인증한다")
    void authenticatesByUserId() throws Exception {
        given(userRepository.findById(1L)).willReturn(Optional.of(user(1L, "alice")));
        String token = jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), 0);

        Authentication auth = run(token);

        assertThat(auth).isNotNull();
        CustomUserDetails principal = (CustomUserDetails) auth.getPrincipal();
        assertThat(principal.getUserId()).isEqualTo(1L);
        verify(userRepository, never()).findByUsername(anyString());
    }

    @Test
    @DisplayName("회귀: username이 바뀌어도 기존 토큰은 같은 userId로 인증되고, 같은 이름을 가진 다른 사용자로 인증되지 않는다")
    void usernameChanged_tokenStillMapsToSameUser() throws Exception {
        // 토큰 발급 시점: 1번 사용자 이름 "old". 이후 1번은 "renamed"로 변경, 2번이 "old"를 새로 획득
        String token = jwtUtil.createAccessToken(1L, "old", Set.of("USER"), 0);
        given(userRepository.findById(1L)).willReturn(Optional.of(user(1L, "renamed")));
        org.mockito.Mockito.lenient().when(userRepository.findByUsername("old")).thenReturn(Optional.of(user(2L, "old")));

        Authentication auth = run(token);

        assertThat(auth).isNotNull();
        CustomUserDetails principal = (CustomUserDetails) auth.getPrincipal();
        assertThat(principal.getUserId()).isEqualTo(1L);
        assertThat(principal.getUsername()).isEqualTo("renamed");
        verify(userRepository, never()).findByUsername(anyString());
    }

    @Test
    @DisplayName("userId 클레임이 없는 토큰은 인증되지 않고 조회도 하지 않는다")
    void noUserIdClaim_notAuthenticated() throws Exception {
        Authentication auth = run(JwtTestSupport.tokenWithoutUserId("alice"));

        assertThat(auth).isNull();
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("만료·위조 토큰은 인증되지 않고 체인은 계속 진행된다")
    void invalidToken_notAuthenticated() throws Exception {
        assertThat(run(JwtTestSupport.expiredToken(1L, "a"))).isNull();
    }

    @Test
    @DisplayName("토큰이 없으면 인증되지 않는다")
    void noToken() throws Exception {
        assertThat(run(null)).isNull();
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("탈퇴한 사용자의 토큰은 인증되지 않는다")
    void deletedUser_notAuthenticated() throws Exception {
        given(userRepository.findById(1L)).willReturn(Optional.empty());

        assertThat(run(jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), 0))).isNull();
    }

    @Test
    @DisplayName("토큰 버전이 현재 회원 버전과 같으면 인증된다")
    void sameVersion_authenticated() throws Exception {
        given(userRepository.findById(1L)).willReturn(Optional.of(user(1L, "alice", 2)));

        Authentication auth = run(jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), 2));

        assertThat(auth).isNotNull();
        assertThat(((CustomUserDetails) auth.getPrincipal()).getTokenVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("토큰 버전이 현재 회원 버전과 다르면 인증이 설정되지 않는다")
    void versionMismatch_notAuthenticated() throws Exception {
        given(userRepository.findById(1L)).willReturn(Optional.of(user(1L, "alice", 1)));

        assertThat(run(jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), 0))).isNull();
    }

    @Test
    @DisplayName("회귀: 비밀번호 변경으로 버전이 오르면 변경 전에 발급된 토큰은 거부되고 새 토큰은 허용된다")
    void afterPasswordChange_oldTokenRejected() throws Exception {
        User u = user(1L, "alice", 0);
        String oldToken = jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), u.getTokenVersion());
        given(userRepository.findById(1L)).willReturn(Optional.of(u));
        assertThat(run(oldToken)).isNotNull();
        SecurityContextHolder.clearContext();

        u.increaseTokenVersion(); // 비밀번호 변경

        assertThat(filterRun(oldToken)).isNull();
        SecurityContextHolder.clearContext();
        assertThat(filterRun(jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), u.getTokenVersion()))).isNotNull();
    }

    @Test
    @DisplayName("tokenVersion 클레임이 없는 토큰은 인증되지 않고 조회도 하지 않는다")
    void noVersionClaim_notAuthenticated() throws Exception {
        assertThat(run(JwtTestSupport.tokenWithoutVersion(1L, "alice"))).isNull();
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("DB 장애(DataAccessException)는 삼키지 않고 전파하며 체인은 호출되지 않는다")
    void dataAccessException_propagates() {
        given(userRepository.findById(1L)).willThrow(new org.springframework.dao.QueryTimeoutException("db down"));
        String token = jwtUtil.createAccessToken(1L, "alice", Set.of("USER"), 0);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> filter().doFilter(requestWith(token), new MockHttpServletResponse(), chain))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        org.mockito.Mockito.verifyNoInteractions(chain);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("빈 Bearer 토큰은 인증 없이 통과하고 조회하지 않는다")
    void emptyBearer_passesWithoutAuth() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer ");
        filter().doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    private Authentication filterRun(String token) throws Exception {
        filter().doFilter(requestWith(token), new MockHttpServletResponse(), chain);
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
