package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.LoginRequest;
import com.devterse.terselog.api.auth.dto.response.AuthResponse;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtProperties;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RotatedToken;
import com.devterse.terselog.api.auth.security.CookieUtil;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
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
@RequiredArgsConstructor
public class AuthService {

    private final JwtUtil jwtUtil;
    private final JwtProperties jwtProperties;
    private final CustomUserDetailsService customUserDetailsService;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AttemptLimitRepository attemptLimitRepository;
    private final UserRepository userRepository;
    private final SessionRevocationService sessionRevocationService;

    /**
     * 로그인: 인증 후 Access Token은 응답 본문, Refresh Token은 HttpOnly 쿠키로 발급.
     * 비밀번호 비교에 쓴 해시와 같은 조회 결과(principal)의 tokenVersion으로 발급하고, 이메일 인증 여부도 그 결과로 판단한다.
     * 다시 조회하면 비교 도중 비밀번호가 바뀐 경우 옛 비밀번호로 새 버전의 토큰을 받을 수 있다.
     * <p>
     * 시도는 비밀번호 비교 전에 두 키로 센다: 같은 IP의 전체 시도(IP 한도)와 같은 IP의 이 계정 시도(회원 한도).
     * 회원 키에 IP를 넣어 남의 이메일로 일부러 틀려도 공격자의 IP에서만 잠긴다. 있는 회원·없는 회원을 같게 처리해
     * 응답으로 계정 존재 여부가 드러나지 않는다.
     */
    public AuthResponse login(LoginRequest request, String clientIp, HttpServletResponse response) {
        String email = request.getEmail();
        // 여러 이메일을 돌아가며 대입하는 것을 막는 IP 전체 한도. 잠기면 회원 키는 세지 않는다
        if (!attemptLimitRepository.tryIpAttempt(clientIp)) {
            throw AuthException.loginLocked();
        }
        // 있는 회원은 id로 센다(이메일 변형으로 잠금 우회 방지). 비밀번호 비교 전에 먼저 세서 동시 요청도 한도를 넘지 못한다
        Long userId = userRepository.findIdByEmail(email).map(UserRepository.UserIdOnly::getId).orElse(null);
        String attemptKey = AttemptLimitRepository.key(userId, email, clientIp);
        if (!attemptLimitRepository.tryAttempt(attemptKey)) {
            // 비밀번호를 비교하지 않았으므로 IP 합계에서 되돌린다(잠긴 계정 재시도로 같은 IP의 다른 사용자까지 잠기지 않게)
            attemptLimitRepository.undoIpAttempt(clientIp);
            throw AuthException.loginLocked();
        }

        // 실패는 위에서 이미 셌으므로 따로 기록하지 않는다
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.getPassword()));

        attemptLimitRepository.reset(attemptKey);
        attemptLimitRepository.undoIpAttempt(clientIp);
        CustomUserDetails principal = (CustomUserDetails) authentication.getPrincipal();
        // 이메일을 인증하지 않은 회원은 토큰을 주지 않는다. 비밀번호가 맞은 뒤에만 알려 주므로 인증 여부로 계정 존재가 드러나지 않는다.
        // 인증 여부도 비밀번호 비교에 쓴 같은 조회 결과(principal)로 판단한다(tokenVersion과 같은 이유, 다시 조회하지 않는다)
        if (!principal.isEmailVerified()) {
            throw AuthException.emailNotVerified();
        }
        return issueTokens(principal, Instant.now(), response);
    }

    /**
     * 소셜 로그인(OAuthService)이 회원을 확인한 뒤의 토큰 발급. 이메일 로그인과 같이 이메일을 인증하지 않은 회원
     * (연결한 뒤 이메일을 바꾸고 새 주소를 인증하지 않은 경우)은 403(a022)이다.
     */
    AuthResponse loginBySocialAccount(Long userId, HttpServletResponse response) {
        CustomUserDetails user = customUserDetailsService.loadUserById(userId);
        if (!user.isEmailVerified()) {
            throw AuthException.emailNotVerified();
        }
        return issueTokens(user, Instant.now(), response);
    }

    /**
     * Access Token 갱신: 기존 Refresh Token은 폐기하고 새로 발급(Rotation).
     * Refresh Token 발급 시점의 tokenVersion이 회원의 현재 버전과 다르면(비밀번호 변경 등) 거부한다.
     * 비밀번호 변경·탈퇴의 일괄 삭제는 DB 커밋 후(afterCommit)에 실행되므로, 커밋과 삭제 사이에 발급된 토큰은 이 버전 비교로 막는다.
     * 회원이 없으면(탈퇴와 경쟁한 토큰) 계정 존재 여부를 드러내지 않도록 404 대신 같은 401로 응답한다.
     * <p>
     * 폐기한 토큰은 {@code refresh:used:{토큰 해시}}로 표시하고, 표시된 토큰이 grace 뒤에 다시 오면(탈취 징후) 그 회원의 모든 세션을 끊는다
     * (tokenVersion 증가로 Access Token까지). 표시는 GETDEL과 같은 Lua 실행 안에서 남기고, 이후 검증에 실패하면 지운다.
     * 최초 로그인 시각(세션 시작)은 로테이션해도 유지하고, {@code app.jwt.refresh-absolute-max}가 지나면 재로그인하게 한다.
     * 401이면 쓸 수 없는 Refresh 쿠키를 지운다(Path {@code /api/v1/auth}).
     * <p>
     * 표시된 토큰이 grace 안에 다시 오면 새 토큰을 또 발급한다. 갱신 응답이 오기 전에 새로고침하면 브라우저가 새 쿠키를 못 받아
     * 옛 쿠키로 다시 오는데(여러 탭의 동시 갱신도 같다), 거부하면 로그인이 풀리기 때문이다. 회원·버전·절대 만료를 똑같이 검증하고,
     * 로그아웃한 세션이면 거부한다. 이때의 401은 쿠키를 지우지 않는다(다른 요청이 심은 새 쿠키를 늦게 도착한 이 응답이 지우지 않게).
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

    // grace 안 재사용인데 발급할 수 없으면 빈 값(쿠키를 지우지 않는 401). 그 외 거부는 AuthException
    private Optional<AuthResponse> rotate(String refreshToken, HttpServletResponse response) {
        if (refreshToken == null) {
            throw AuthException.refreshTokenInvalid();
        }
        // GETDEL로 조회와 폐기를 한 번에 처리해, 같은 토큰의 동시 요청 중 하나만 성공한다.
        // 폐기 표시도 같은 Lua 실행 안에서 남긴다. 따로 남기면 그 사이 같은 쿠키로 온 동시 요청이 값도 표시도 못 보고
        // 일반 401로 쿠키를 지워, 먼저 성공한 요청이 심은 새 쿠키까지 지운다
        Instant now = Instant.now();
        Optional<RefreshTokenOwner> found;
        try {
            found = refreshTokenRepository.rotateAndGetOwner(refreshToken, now, jwtProperties.getRefreshTtl());
        } catch (DataAccessException e) {
            // 스크립트는 Redis에서 실행됐는데 응답만 잃었을 수 있다(타임아웃). 표시가 남으면 grace 뒤 재시도를 재사용으로 판단해
            // 현재 세션까지 끊으므로 지운다. 요청은 그대로 실패시킨다(Refresh는 fail-closed)
            clearRotatedMark(refreshToken, e);
            throw e;
        }
        if (found.isEmpty()) {
            Optional<RotatedToken> rotated = refreshTokenRepository.findRotated(refreshToken);
            if (rotated.isEmpty()) {
                throw AuthException.refreshTokenInvalid();
            }
            // 폐기 직후(grace 안)의 재사용은 응답을 못 받았거나 동시에 갱신한 경우로 보고 다시 발급한다. 폐기 시각은 그대로라 grace가 늘어나지 않는다
            if (now.isBefore(rotated.get().rotatedAt().plus(jwtProperties.getRefreshReuseGrace()))) {
                return reissueWithinGrace(rotated.get().owner(), now, response);
            }
            // grace 뒤의 재사용은 탈취로 보고 그 회원의 모든 세션을 끊는다(탈취자가 이미 받은 Access Token도 버전 불일치로 막는다)
            Long userId = rotated.get().owner().userId();
            log.warn("폐기된 Refresh Token 재사용 탐지: userId={}", userId);
            sessionRevocationService.revokeAllSessionsOrDeleteRefresh(userId);
            throw AuthException.refreshTokenReused();
        }
        RefreshTokenOwner owner = found.get();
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

    private Optional<AuthResponse> reissueWithinGrace(RefreshTokenOwner owner, Instant now, HttpServletResponse response) {
        if (refreshTokenRepository.isSessionEnded(owner)) {
            return Optional.empty();
        }
        try {
            return Optional.of(issueTokens(loadValidUser(owner, now), owner.sessionStartedAt(), response));
        } catch (AuthException e) {
            return Optional.empty();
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
        if (!now.isBefore(owner.sessionStartedAt().plus(jwtProperties.getRefreshAbsoluteMax()))) {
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
     * 대신 세션을 끝난 것으로 grace 동안 표시해, 직전에 폐기된 토큰으로 다시 발급받지 못하게 한다.
     */
    public void logout(String refreshToken, HttpServletResponse response) {
        if (refreshToken != null) {
            refreshTokenRepository.endSession(refreshToken, jwtProperties.getRefreshReuseGrace());
        }
        addRefreshCookieDeletion(response);
    }

    /**
     * 모든 기기에서 로그아웃. tokenVersion을 올려 모든 Access Token(이 요청의 토큰 포함)을 무효화하고, 커밋 후 Refresh Token을 일괄 삭제한다
     * ({@link SessionRevocationService#revokeAllSessions}, 자체 트랜잭션). 동시 수정 충돌은 409(1003)로 응답되고 아무것도 바뀌지 않는다.
     */
    public void logoutAll(HttpServletResponse response) {
        Long userId = SecurityUtil.getLoginUserId();
        sessionRevocationService.revokeAllSessions(userId);
        log.info("모든 기기에서 로그아웃: userId={}", userId);
        addRefreshCookieDeletion(response);
    }

    private AuthResponse issueTokens(CustomUserDetails user, Instant sessionStartedAt, HttpServletResponse response) {
        // roles 클레임은 접두사 없는 Role 이름(USER, ADMIN)으로 담는다
        Set<String> roles = user.getAuthorities().stream()
                .map(authority -> authority.getAuthority().substring(AuthConstants.ROLE_PREFIX.length()))
                .collect(Collectors.toSet());
        String accessToken = jwtUtil.createAccessToken(user.getUserId(), roles, user.getTokenVersion());

        // 절대 만료를 넘지 않게 Refresh TTL을 줄인다(세션 시작 + 최대 기간에 토큰·쿠키가 함께 만료된다)
        Duration untilAbsoluteExpiry = Duration.between(Instant.now(), sessionStartedAt.plus(jwtProperties.getRefreshAbsoluteMax()));
        Duration refreshTtl = min(jwtProperties.getRefreshTtl(), untilAbsoluteExpiry);
        if (refreshTtl.isNegative() || refreshTtl.isZero()) {
            throw AuthException.refreshTokenInvalid();
        }
        String refreshToken = refreshTokenRepository.issue(
                new RefreshTokenOwner(user.getUserId(), user.getTokenVersion(), sessionStartedAt), refreshTtl);

        ResponseCookie cookie = CookieUtil.createCookie(AuthConstants.REFRESH_TOKEN, refreshToken,
                AuthConstants.AUTH_BASE_PATH, refreshTtl.toSeconds());
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return AuthResponse.of(accessToken);
    }

    private static void addRefreshCookieDeletion(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, CookieUtil.deleteCookie(AuthConstants.REFRESH_TOKEN, AuthConstants.AUTH_BASE_PATH).toString());
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
