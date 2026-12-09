package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JwtHandshakeInterceptorTest {

    private final JwtUtil jwtUtil = JwtTestSupport.jwtUtil();
    private final UserRepository userRepository = org.mockito.Mockito.mock(UserRepository.class);
    private final JwtHandshakeInterceptor interceptor =
            new JwtHandshakeInterceptor(jwtUtil, new CustomUserDetailsService(userRepository));

    private User user(Long id, int tokenVersion) {
        User u = User.builder().username("u" + id).email("u" + id + "@t.com").password("enc")
                .roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(u, "id", id);
        ReflectionTestUtils.setField(u, "tokenVersion", tokenVersion);
        return u;
    }

    @org.junit.jupiter.api.BeforeEach
    void stubUsers() {
        org.mockito.BDDMockito.given(userRepository.findById(7L)).willReturn(Optional.of(user(7L, 0)));
        org.mockito.BDDMockito.given(userRepository.findById(8L)).willReturn(Optional.of(user(8L, 0)));
    }

    private boolean handshake(MockHttpServletRequest req, MockHttpServletResponse res, Map<String, Object> attrs) {
        return interceptor.beforeHandshake(new ServletServerHttpRequest(req), new ServletServerHttpResponse(res), null, attrs);
    }

    @Test
    @DisplayName("헤더 토큰이 유효하면 세션 속성 USER_ID(Long)에 userId가 들어간다")
    void header_putsUserId() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 0));
        Map<String, Object> attrs = new HashMap<>();

        boolean ok = handshake(req, new MockHttpServletResponse(), attrs);

        assertThat(ok).isTrue();
        assertThat(attrs.get(AuthConstants.USER_ID)).isEqualTo(7L);
    }

    @Test
    @DisplayName("쿼리 파라미터 토큰도 허용된다")
    void query_putsUserId() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setParameter("token", "Bearer " + jwtUtil.createAccessToken(8L, "bob", Set.of("USER"), 0));
        Map<String, Object> attrs = new HashMap<>();

        assertThat(handshake(req, new MockHttpServletResponse(), attrs)).isTrue();
        assertThat(attrs.get(AuthConstants.USER_ID)).isEqualTo(8L);
    }

    @Test
    @DisplayName("userId 클레임이 없는 토큰은 401로 거부되고 속성이 남지 않는다")
    void noUserIdClaim_rejected() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + JwtTestSupport.tokenWithoutUserId("alice"));
        MockHttpServletResponse res = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        assertThat(handshake(req, res, attrs)).isFalse();
        assertThat(res.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("토큰이 없으면 401로 거부된다")
    void noToken_rejected() {
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertThat(handshake(new MockHttpServletRequest(), res, new HashMap<>())).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("토큰 버전이 현재 회원 버전과 다르면 401로 거부되고 속성이 남지 않는다")
    void versionMismatch_rejected() {
        org.mockito.BDDMockito.given(userRepository.findById(9L)).willReturn(Optional.of(user(9L, 1)));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + jwtUtil.createAccessToken(9L, "u9", Set.of("USER"), 0));
        MockHttpServletResponse res = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        assertThat(handshake(req, res, attrs)).isFalse();
        assertThat(res.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("tokenVersion 클레임이 없는 토큰은 401로 거부된다")
    void noVersionClaim_rejected() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + JwtTestSupport.tokenWithoutVersion(7L, "alice"));
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertThat(handshake(req, res, new HashMap<>())).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("탈퇴한 회원의 토큰은 401로 거부된다")
    void deletedUser_rejected() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + jwtUtil.createAccessToken(77L, "ghost", Set.of("USER"), 0));
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertThat(handshake(req, res, new HashMap<>())).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("JwtException(서명 불량 토큰)은 401로 거부된다")
    void jwtException_rejected() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer not.a.jwt");
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertThat(handshake(req, res, new HashMap<>())).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("AuthenticationException이 발생하면 false + 401이다")
    void authenticationException_rejected() {
        JwtUtil mockJwt = org.mockito.Mockito.mock(JwtUtil.class);
        CustomUserDetailsService svc = org.mockito.Mockito.mock(CustomUserDetailsService.class);
        org.mockito.BDDMockito.given(svc.loadUserByAccessToken(org.mockito.ArgumentMatchers.any()))
                .willThrow(new org.springframework.security.authentication.BadCredentialsException("bad"));
        JwtHandshakeInterceptor target = new JwtHandshakeInterceptor(mockJwt, svc);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer abc");
        MockHttpServletResponse res = new MockHttpServletResponse();

        boolean ok = target.beforeHandshake(new ServletServerHttpRequest(req), new ServletServerHttpResponse(res), null, new HashMap<>());

        assertThat(ok).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("CustomException이 발생하면 false + 401이다")
    void customException_rejected() {
        JwtUtil mockJwt = org.mockito.Mockito.mock(JwtUtil.class);
        CustomUserDetailsService svc = org.mockito.Mockito.mock(CustomUserDetailsService.class);
        org.mockito.BDDMockito.given(svc.loadUserByAccessToken(org.mockito.ArgumentMatchers.any()))
                .willThrow(com.devterse.terselog.api.common.exception.CustomException.of(com.devterse.terselog.api.common.constant.ResponseCode.NOT_FOUND));
        JwtHandshakeInterceptor target = new JwtHandshakeInterceptor(mockJwt, svc);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer abc");
        MockHttpServletResponse res = new MockHttpServletResponse();

        boolean ok = target.beforeHandshake(new ServletServerHttpRequest(req), new ServletServerHttpResponse(res), null, new HashMap<>());

        assertThat(ok).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("DataAccessException은 거부로 삼키지 않고 전파된다")
    void dataAccessException_propagates() {
        org.mockito.BDDMockito.given(userRepository.findById(7L))
                .willThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + jwtUtil.createAccessToken(7L, "alice", Set.of("USER"), 0));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handshake(req, new MockHttpServletResponse(), new HashMap<>()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
