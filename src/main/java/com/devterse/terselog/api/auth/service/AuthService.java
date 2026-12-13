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
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RotatedToken;
import com.devterse.terselog.api.common.util.CookieUtil;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AuthService {

    public static final String REFRESH_ABSOLUTE_MAX_KEY = "app.jwt.refresh-absolute-max";
    public static final String REFRESH_REUSE_GRACE_KEY = "app.jwt.refresh-reuse-grace";

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService customUserDetailsService;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginAttemptRepository loginAttemptRepository;
    private final UserRepository userRepository;
    private final SessionRevocationService sessionRevocationService;
    // 최초 로그인부터 로테이션을 이어 가도 세션을 유지할 수 있는 최대 기간
    private final Duration refreshAbsoluteMax;
    // 로테이션 직후 이 시간 안의 재사용은 탈취가 아니라 동시 갱신(여러 탭 등)으로 보고 일괄 무효화하지 않는다
    private final Duration refreshReuseGrace;

    public AuthService(JwtUtil jwtUtil,
                       CustomUserDetailsService customUserDetailsService,
                       AuthenticationManager authenticationManager,
                       RefreshTokenRepository refreshTokenRepository,
                       LoginAttemptRepository loginAttemptRepository,
                       UserRepository userRepository,
                       SessionRevocationService sessionRevocationService,
                       @Value("${" + REFRESH_ABSOLUTE_MAX_KEY + "}") Duration refreshAbsoluteMax,
                       @Value("${" + REFRESH_REUSE_GRACE_KEY + "}") Duration refreshReuseGrace) {
        this.jwtUtil = jwtUtil;
        this.customUserDetailsService = customUserDetailsService;
        this.authenticationManager = authenticationManager;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginAttemptRepository = loginAttemptRepository;
        this.userRepository = userRepository;
        this.sessionRevocationService = sessionRevocationService;
        this.refreshAbsoluteMax = refreshAbsoluteMax;
        this.refreshReuseGrace = refreshReuseGrace;
    }

    /**
     * 로그인: 인증 후 Access Token은 응답 본문, Refresh Token은 HttpOnly 쿠키로 발급.
     * 비밀번호 비교에 쓴 해시와 같은 조회 결과(principal)의 tokenVersion으로 발급한다.
     * 다시 조회하면 비교 도중 비밀번호가 바뀐 경우 옛 비밀번호로 새 버전의 토큰을 받을 수 있다.
     * <p>
     * 시도는 비밀번호 비교 전에 두 키로 센다: 같은 IP의 전체 시도(IP 한도)와 같은 IP의 이 아이디 시도(회원 한도).
     * 회원 키에 IP를 넣어 남의 아이디로 일부러 틀려도 공격자의 IP에서만 잠긴다. 있는 회원·없는 회원을 같게 처리해
     * 응답으로 계정 존재 여부가 드러나지 않는다.
     */
    public AuthResponse login(AuthRequest request, String clientIp, HttpServletResponse response) {
        String username = request.getUsername();
        // 여러 아이디를 돌아가며 대입하는 것을 막는 IP 전체 한도. 잠기면 회원 키는 세지 않는다
        if (!loginAttemptRepository.tryIpAttempt(clientIp)) {
            throw AuthException.loginLocked();
        }
        // 있는 회원은 id로 센다(아이디 변형으로 잠금 우회 방지). 비밀번호 비교 전에 먼저 세서 동시 요청도 한도를 넘지 못한다
        Long userId = userRepository.findByUsername(username).map(User::getId).orElse(null);
        String attemptKey = LoginAttemptRepository.key(userId, username, clientIp);
        if (!loginAttemptRepository.tryAttempt(attemptKey)) {
            // 비밀번호를 비교하지 않았으므로 IP 합계에서 되돌린다(잠긴 계정 재시도로 같은 IP의 다른 사용자까지 잠기지 않게)
            loginAttemptRepository.undoIpAttempt(clientIp);
            throw AuthException.loginLocked();
        }

        // 실패는 위에서 이미 셌으므로 따로 기록하지 않는다
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, request.getPassword()));

        loginAttemptRepository.reset(attemptKey);
        loginAttemptRepository.undoIpAttempt(clientIp);
        return issueTokens((CustomUserDetails) authentication.getPrincipal(), Instant.now(), response);
    }

    /**
     * Access Token 갱신: 기존 Refresh Token은 폐기하고 새로 발급(Rotation).
     * Refresh Token 발급 시점의 tokenVersion이 회원의 현재 버전과 다르면(비밀번호 변경 등) 거부한다.
     * 비밀번호 변경·탈퇴의 일괄 삭제는 DB 커밋 후(afterCommit)에 실행되므로, 커밋과 삭제 사이에 발급된 토큰은 이 버전 비교로 막는다.
     * 회원이 없으면(탈퇴와 경쟁한 토큰) 계정 존재 여부를 드러내지 않도록 404 대신 같은 401로 응답한다.
     * <p>
     * 폐기한 토큰은 {@code refresh:used:{token}}으로 표시하고, 표시된 토큰이 grace 뒤에 다시 오면(탈취 징후) 그 회원의 모든 세션을 끊는다
     * (tokenVersion 증가로 Access Token까지). 표시는 GETDEL 직후에 남기고, 이후 검증에 실패하면 지운다.
     * 최초 로그인 시각(세션 시작)은 로테이션해도 유지하고, {@code app.jwt.refresh-absolute-max}가 지나면 재로그인하게 한다.
     * 401이면 쓸 수 없는 Refresh 쿠키를 지운다(새 Path와 옛 {@code /} 모두).
     * 단, grace 안의 재사용(동시 갱신)은 쿠키를 지우지 않는다. 먼저 성공한 요청이 심은 새 쿠키를 늦게 도착한 이 응답이 지우지 않게 한다.
     */
    public AuthResponse refreshAccessToken(String refreshToken, HttpServletResponse response) {
        Optional<AuthResponse> issued;
        try {
            issued = rotate(refreshToken, response);
        } catch (AuthException e) {
            addRefreshCookieDeletion(response);
            throw e;
        }
        return issued.orElseThrow(AuthException::refreshTokenInvalid);
    }

    // 동시 갱신(grace 안 재사용)이면 빈 값. 그 외 거부는 AuthException
    private Optional<AuthResponse> rotate(String refreshToken, HttpServletResponse response) {
        if (refreshToken == null) {
            throw AuthException.refreshTokenInvalid();
        }
        // GETDEL로 조회와 폐기를 한 번에 처리해, 같은 토큰의 동시 요청 중 하나만 성공한다
        Optional<RefreshTokenOwner> found = refreshTokenRepository.deleteAndGetOwner(refreshToken);
        if (found.isEmpty()) {
            Optional<RotatedToken> rotated = refreshTokenRepository.findRotated(refreshToken);
            if (rotated.isEmpty()) {
                throw AuthException.refreshTokenInvalid();
            }
            // 폐기 직후(grace 안)의 재사용은 같은 쿠키로 동시에 갱신한 경우(여러 탭 등)로 보고 이 요청만 거부한다
            if (Instant.now().isBefore(rotated.get().rotatedAt().plus(refreshReuseGrace))) {
                return Optional.empty();
            }
            // grace 뒤의 재사용은 탈취로 보고 그 회원의 모든 세션을 끊는다(탈취자가 이미 받은 Access Token도 버전 불일치로 막는다)
            revokeAllSessions(rotated.get().userId());
            throw AuthException.refreshTokenReused();
        }
        RefreshTokenOwner owner = found.get();
        Instant now = Instant.now();
        // 폐기 표시는 GETDEL 바로 뒤에 남긴다. 검증(DB 조회) 뒤에 남기면 그 사이 같은 쿠키로 온 동시 요청이 표시를 못 보고
        // 일반 401로 쿠키를 지워, 먼저 성공한 요청이 심은 새 쿠키까지 지운다
        refreshTokenRepository.markRotated(refreshToken, new RotatedToken(owner.userId(), now), jwtUtil.getRefreshTtl());
        try {
            CustomUserDetails user = loadValidUser(owner, now);
            return Optional.of(issueTokens(user, owner.sessionStartedAt(), response));
        } catch (RuntimeException e) {
            // 로테이션하지 못한 토큰의 표시는 지운다. 이미 무효인 토큰(버전 불일치·탈퇴·절대 만료)이나 일시 오류로 실패한 토큰이
            // grace 뒤에 다시 왔을 때 재사용으로 판단해 그 회원의 현재 세션까지 끊지 않게 한다
            clearRotatedMark(refreshToken, e);
            throw e;
        }
    }

    // 토큰 소유 회원이 있고, 발급 시점의 tokenVersion이 현재와 같고, 절대 만료 전이면 그 회원. 아니면 401
    private CustomUserDetails loadValidUser(RefreshTokenOwner owner, Instant now) {
        CustomUserDetails user;
        try {
            user = customUserDetailsService.loadUserById(owner.userId());
        } catch (UserException e) {
            throw AuthException.refreshTokenInvalid();
        }
        if (user.getTokenVersion() != owner.tokenVersion()) {
            throw AuthException.refreshTokenInvalid();
        }
        if (!now.isBefore(owner.sessionStartedAt().plus(refreshAbsoluteMax))) {
            throw AuthException.refreshTokenInvalid();
        }
        return user;
    }

    // 표시 삭제에 실패해도 원래 예외(401 등)로 응답한다
    private void clearRotatedMark(String refreshToken, RuntimeException original) {
        try {
            refreshTokenRepository.deleteRotated(refreshToken);
        } catch (RuntimeException e) {
            original.addSuppressed(e);
            log.warn("Refresh Token 폐기 표시 삭제 실패: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * 로그아웃: Refresh Token 폐기 및 쿠키 삭제.
     * 로그아웃한 토큰은 재사용 표시를 남기지 않는다(로그아웃과 동시에 다른 탭이 갱신해도 다른 기기 세션을 끊지 않게).
     */
    public void logout(String refreshToken, HttpServletResponse response) {
        if (refreshToken != null) {
            refreshTokenRepository.deleteAndGetOwner(refreshToken);
        }
        addRefreshCookieDeletion(response);
    }

    // 무효화에 실패해도(동시 수정 충돌 등) 재사용 응답(401)은 그대로 보내고, Refresh Token만이라도 바로 지운다
    private void revokeAllSessions(Long userId) {
        try {
            sessionRevocationService.revokeAllSessions(userId);
            log.warn("폐기된 Refresh Token 재사용 탐지, 회원의 모든 세션 무효화: userId={}", userId);
        } catch (RuntimeException e) {
            log.error("Refresh Token 재사용의 세션 무효화 실패, Refresh Token만 삭제: userId={}", userId, e);
            refreshTokenRepository.deleteAllByUserId(userId);
        }
    }

    private AuthResponse issueTokens(CustomUserDetails user, Instant sessionStartedAt, HttpServletResponse response) {
        // roles 클레임은 접두사 없는 Role 이름(USER, ADMIN)으로 담는다
        Set<String> roles = user.getAuthorities().stream()
                .map(authority -> authority.getAuthority().substring(AuthConstants.ROLE_PREFIX.length()))
                .collect(Collectors.toSet());
        String accessToken = jwtUtil.createAccessToken(user.getUserId(), user.getUsername(), roles, user.getTokenVersion());

        // 절대 만료를 넘지 않게 Refresh TTL을 줄인다(세션 시작 + 최대 기간에 토큰·쿠키가 함께 만료된다)
        Duration untilAbsoluteExpiry = Duration.between(Instant.now(), sessionStartedAt.plus(refreshAbsoluteMax));
        Duration refreshTtl = min(jwtUtil.getRefreshTtl(), untilAbsoluteExpiry);
        if (refreshTtl.isNegative() || refreshTtl.isZero()) {
            throw AuthException.refreshTokenInvalid();
        }
        String refreshToken = jwtUtil.createRefreshToken();
        refreshTokenRepository.save(refreshToken,
                new RefreshTokenOwner(user.getUserId(), user.getTokenVersion(), sessionStartedAt), refreshTtl);

        ResponseCookie cookie = CookieUtil.createCookie(AuthConstants.REFRESH_TOKEN, refreshToken,
                AuthConstants.AUTH_BASE_PATH, refreshTtl.toSeconds(), true, true);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        addLegacyCookieDeletion(response);

        return AuthResponse.of(accessToken);
    }

    private static void addRefreshCookieDeletion(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, CookieUtil.deleteCookie(AuthConstants.REFRESH_TOKEN, AuthConstants.AUTH_BASE_PATH).toString());
        addLegacyCookieDeletion(response);
    }

    // Path=/로 발급했던 이전 쿠키를 지운다(전환용). Refresh TTL이 지나면 남은 이전 쿠키가 없으므로 제거해도 된다
    private static void addLegacyCookieDeletion(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE,
                CookieUtil.deleteCookie(AuthConstants.REFRESH_TOKEN, AuthConstants.LEGACY_REFRESH_TOKEN_COOKIE_PATH).toString());
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
