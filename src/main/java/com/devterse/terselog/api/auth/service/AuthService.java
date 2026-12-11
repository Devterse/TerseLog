package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.AuthRequest;
import com.devterse.terselog.api.auth.dto.response.AuthResponse;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.common.util.CookieUtil;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService customUserDetailsService;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginAttemptRepository loginAttemptRepository;
    private final UserRepository userRepository;

    /**
     * 로그인: 인증 후 Access Token은 응답 본문, Refresh Token은 HttpOnly 쿠키로 발급.
     * 비밀번호 비교에 쓴 해시와 같은 조회 결과(principal)의 tokenVersion으로 발급한다.
     * 다시 조회하면 비교 도중 비밀번호가 바뀐 경우 옛 비밀번호로 새 버전의 토큰을 받을 수 있다.
     */
    public AuthResponse login(AuthRequest request, HttpServletResponse response) {
        String username = request.getUsername();
        // 있는 회원은 id로 센다(아이디 변형으로 잠금 우회 방지). 비밀번호 비교 전에 먼저 세서 동시 요청도 한도를 넘지 못한다
        Long userId = userRepository.findByUsername(username).map(User::getId).orElse(null);
        String attemptKey = LoginAttemptRepository.key(userId, username);
        if (!loginAttemptRepository.tryAttempt(attemptKey)) {
            throw AuthException.loginLocked();
        }

        // 실패는 위에서 이미 셌으므로 따로 기록하지 않는다
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, request.getPassword()));

        loginAttemptRepository.reset(attemptKey);
        return issueTokens((CustomUserDetails) authentication.getPrincipal(), response);
    }

    /**
     * Access Token 갱신: 기존 Refresh Token은 폐기하고 새로 발급(Rotation).
     * Refresh Token 발급 시점의 tokenVersion이 회원의 현재 버전과 다르면(비밀번호 변경 등) 거부한다.
     * 비밀번호 변경·탈퇴의 일괄 삭제는 DB 커밋 후(afterCommit)에 실행되므로, 커밋과 삭제 사이에 발급된 토큰은 이 버전 비교로 막는다.
     * 회원이 없으면(탈퇴와 경쟁한 토큰) 계정 존재 여부를 드러내지 않도록 404 대신 같은 401로 응답한다.
     */
    public AuthResponse refreshAccessToken(String refreshToken, HttpServletResponse response) {
        if (refreshToken == null) {
            throw AuthException.refreshTokenInvalid();
        }
        // GETDEL로 조회와 폐기를 한 번에 처리해, 같은 토큰의 동시 요청 중 하나만 성공한다
        RefreshTokenOwner owner = refreshTokenRepository.deleteAndGetOwner(refreshToken).orElseThrow(AuthException::refreshTokenInvalid);
        CustomUserDetails user;
        try {
            user = customUserDetailsService.loadUserById(owner.userId());
        } catch (UserException e) {
            throw AuthException.refreshTokenInvalid();
        }
        if (user.getTokenVersion() != owner.tokenVersion()) {
            throw AuthException.refreshTokenInvalid();
        }
        return issueTokens(user, response);
    }

    /**
     * 로그아웃: Refresh Token 폐기 및 쿠키 삭제
     */
    public void logout(String refreshToken, HttpServletResponse response) {
        if (refreshToken != null) {
            refreshTokenRepository.deleteAndGetOwner(refreshToken);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, CookieUtil.deleteCookie(AuthConstants.REFRESH_TOKEN).toString());
    }

    private AuthResponse issueTokens(CustomUserDetails user, HttpServletResponse response) {
        // roles 클레임은 접두사 없는 Role 이름(USER, ADMIN)으로 담는다
        Set<String> roles = user.getAuthorities().stream()
                .map(authority -> authority.getAuthority().substring(AuthConstants.ROLE_PREFIX.length()))
                .collect(Collectors.toSet());
        String accessToken = jwtUtil.createAccessToken(user.getUserId(), user.getUsername(), roles, user.getTokenVersion());

        String refreshToken = jwtUtil.createRefreshToken();
        Duration refreshTtl = jwtUtil.getRefreshTtl();
        refreshTokenRepository.save(refreshToken, new RefreshTokenOwner(user.getUserId(), user.getTokenVersion()), refreshTtl);

        ResponseCookie cookie = CookieUtil.createCookie(AuthConstants.REFRESH_TOKEN, refreshToken, refreshTtl.toSeconds(), true, true);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return AuthResponse.of(accessToken);
    }
}
