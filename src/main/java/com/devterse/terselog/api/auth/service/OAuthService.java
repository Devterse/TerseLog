package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.dto.request.OAuthLoginRequest;
import com.devterse.terselog.api.auth.dto.request.OAuthSignupRequest;
import com.devterse.terselog.api.auth.dto.response.AuthResponse;
import com.devterse.terselog.api.auth.dto.response.OAuthLoginResponse;
import com.devterse.terselog.api.auth.dto.response.OAuthStartResponse;
import com.devterse.terselog.api.auth.entity.SocialAccount;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.oauth.OAuthClient;
import com.devterse.terselog.api.auth.oauth.OAuthProfile;
import com.devterse.terselog.api.auth.oauth.OAuthProperties;
import com.devterse.terselog.api.auth.repository.OAuthStateRepository;
import com.devterse.terselog.api.auth.repository.OAuthStateRepository.IssuedState;
import com.devterse.terselog.api.auth.repository.OAuthStateRepository.OAuthState;
import com.devterse.terselog.api.auth.repository.OneTimeTokens;
import com.devterse.terselog.api.auth.repository.SocialAccountRepository;
import com.devterse.terselog.api.auth.security.CookieUtil;
import com.devterse.terselog.api.common.constant.ResponseCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.common.web.ClientIp;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.api.user.service.UserJoinRateLimiter;
import com.devterse.terselog.api.user.service.UserService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 구글·GitHub 로그인(docs/auth.md "소셜 로그인").
 * <ol>
 *   <li>시작: state를 만들어 이 브라우저의 쿠키에 묶고 제공자의 로그인 화면 주소를 준다.</li>
 *   <li>로그인: 돌아온 코드로 제공자의 회원을 확인한다. 연결된 회원이면 로그인하고, 같은 이메일의 회원이 있으면 연결한 뒤 로그인하고,
 *       없으면 가입 토큰을 준다.</li>
 *   <li>가입: 가입 토큰과 닉네임으로 비밀번호 없는 회원을 만들고 로그인한다.</li>
 * </ol>
 * 비밀번호가 없는 회원은 같은 방법으로 제공자에게 다시 확인받아 탈퇴한다. 제공자·Redis 호출은 모두 트랜잭션 밖에서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OAuthService {

    // state 쿠키를 보내는 주소. OAuthController의 주소와 같아야 로그인·가입·탈퇴 요청에 전달된다
    private static final String STATE_COOKIE_PATH = "/api/v1/auth/oauth";
    private static final String RATE_KEY_PREFIX = "oauth:ip:";

    private final OAuthProperties properties;
    private final OAuthClient oauthClient;
    private final OAuthStateRepository stateRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final UserRepository userRepository;
    private final UserService userService;
    private final UserJoinRateLimiter joinRateLimiter;
    private final RateLimiter rateLimiter;
    private final AuthService authService;
    private final JwtUtil jwtUtil;
    private final TransactionOperations transaction;

    /** 키가 설정돼 쓸 수 있는 제공자 */
    public List<OAuthProvider> getProviders() {
        return Arrays.stream(OAuthProvider.values()).filter(properties::isEnabled).toList();
    }

    /** 로그인한 회원에게 연결된 제공자 */
    public List<OAuthProvider> getLinkedProviders() {
        return socialAccountRepository.findAllByUserIdOrderByIdAsc(SecurityUtil.getLoginUserId()).stream()
                .map(SocialAccount::getProvider).distinct().toList();
    }

    public OAuthStartResponse startLogin(OAuthProvider provider, String clientIp, HttpServletResponse response) {
        return start(provider, null, clientIp, response);
    }

    public OAuthStartResponse startWithdraw(OAuthProvider provider, String clientIp, HttpServletResponse response) {
        return start(provider, SecurityUtil.getLoginUserId(), clientIp, response);
    }

    private OAuthStartResponse start(OAuthProvider provider, Long withdrawUserId, String clientIp, HttpServletResponse response) {
        requireEnabled(provider);
        if (!rateLimiter.tryAcquire(RATE_KEY_PREFIX + ClientIp.normalize(clientIp),
                properties.getIpRequestLimit(), properties.getRequestWindow())) {
            throw AuthException.oauthRateLimited();
        }
        IssuedState issued = stateRepository.issue(provider, withdrawUserId, properties.getStateTtl());
        // 시작한 브라우저만 끝낼 수 있게 쿠키에도 둔다. 공격자가 자기 코드가 담긴 주소를 남에게 열게 해 자기 계정으로 로그인시키는 것을 막는다
        response.addHeader(HttpHeaders.SET_COOKIE, CookieUtil.createCookie(AuthConstants.OAUTH_STATE, issued.state(),
                STATE_COOKIE_PATH, properties.getStateTtl().toSeconds()).toString());
        return OAuthStartResponse.of(oauthClient.authorizationUrl(provider, issued.state(), issued.codeVerifier()));
    }

    public OAuthLoginResponse login(OAuthProvider provider, OAuthLoginRequest request, String stateCookie, HttpServletResponse response) {
        OAuthProfile profile = verify(provider, null, request, stateCookie);
        Optional<Long> userId = transaction.execute(status -> findOrLink(profile));
        if (userId.isEmpty()) {
            return OAuthLoginResponse.signupRequired(
                    jwtUtil.createSignupToken(profile, properties.getSignupTokenTtl()), profile.verifiedEmail());
        }
        return OAuthLoginResponse.loggedIn(authService.loginBySocialAccount(userId.get(), response));
    }

    /**
     * 연결된 회원을 찾는다. 없으면 같은 이메일의 회원에 연결한다. 그런 회원도 없으면 빈 값(가입 필요).
     * 제공자와 TerseLog 양쪽에서 모두 확인된 이메일일 때만 연결한다. TerseLog에서 인증하지 않은 계정은 남이 이 이메일로 먼저 만들어 둔 것일 수 있어,
     * 연결하면 그 사람이 아는 비밀번호로 계속 들어올 수 있다.
     */
    private Optional<Long> findOrLink(OAuthProfile profile) {
        Optional<SocialAccount> linked = socialAccountRepository.findByProviderAndProviderUserId(profile.provider(), profile.providerUserId());
        if (linked.isPresent()) {
            return Optional.of(linked.get().getUser().getId());
        }
        if (profile.verifiedEmail() == null) {
            throw AuthException.oauthEmailUnavailable();
        }
        Optional<Long> userId = userRepository.findIdByEmail(profile.verifiedEmail()).map(UserRepository.UserIdOnly::getId);
        if (userId.isEmpty()) {
            return Optional.empty();
        }
        // 확인과 연결 사이에 탈퇴하거나 이메일을 바꾸지 못하게 회원 행을 잠그고 다시 읽는다(탈퇴도 같은 행을 잠근다)
        User user = userRepository.findAllByIdForUpdate(userId.stream().toList()).stream()
                .filter(found -> !found.isDeleted()).findFirst()
                .orElseThrow(() -> CustomException.of(ResponseCode.DATA_CONFLICT));
        if (!OneTimeTokens.isSameEmail(profile.verifiedEmail(), user.getEmail())) {
            throw UserException.emailDuplicate();   // DB가 악센트를 무시하고 찾은 다른 주소다. 연결하지 않고, 유니크 제약 때문에 가입도 할 수 없다
        }
        if (!user.isEmailVerified()) {
            throw AuthException.oauthEmailNotVerified();
        }
        link(user, profile);
        log.info("소셜 계정 연결: userId={}, provider={}", user.getId(), profile.provider());
        return userId;
    }

    public AuthResponse signup(OAuthSignupRequest request, String clientIp, HttpServletResponse response) {
        OAuthProfile profile;
        try {
            profile = jwtUtil.parseSignupToken(request.getSignupToken());
        } catch (JwtException | IllegalArgumentException e) {
            throw AuthException.oauthSignupTokenInvalid();
        }
        joinRateLimiter.check(clientIp);
        Long userId = transaction.execute(status -> {
            User user = userService.joinWithVerifiedEmail(profile.verifiedEmail(), request.getNickname());
            link(user, profile);
            return user.getId();
        });
        return authService.loginBySocialAccount(userId, response);
    }

    /**
     * 연결된 제공자에게 본인임을 다시 확인받아 탈퇴한다(비밀번호가 없는 회원용). 훔친 Access Token만으로는 탈퇴시킬 수 없다.
     * deleteUser가 자기 트랜잭션을 시작해야 하므로 트랜잭션 밖에서 부른다(CredentialService.withdraw와 같다).
     */
    public void withdraw(OAuthProvider provider, OAuthLoginRequest request, String stateCookie) {
        Long userId = SecurityUtil.getLoginUserId();
        OAuthProfile profile = verify(provider, userId, request, stateCookie);
        if (!socialAccountRepository.existsByProviderAndProviderUserIdAndUserId(provider, profile.providerUserId(), userId)) {
            throw AuthException.oauthAccountMismatch();
        }
        userService.deleteUser(userId);
    }

    /** 탈퇴하면 연결도 지운다(같은 트랜잭션). 같은 구글·GitHub 계정으로 다시 가입할 수 있다 */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        socialAccountRepository.deleteByUserId(event.userId());
    }

    // 이 브라우저가 같은 용도(로그인 또는 이 회원의 탈퇴)로 시작한 요청인지 확인하고 제공자의 회원 정보를 받는다
    private OAuthProfile verify(OAuthProvider provider, Long withdrawUserId, OAuthLoginRequest request, String stateCookie) {
        requireEnabled(provider);
        if (!request.getState().equals(stateCookie)) {
            throw AuthException.oauthRequestInvalid();
        }
        OAuthState state = stateRepository.consume(request.getState())
                .filter(found -> found.provider() == provider && Objects.equals(found.withdrawUserId(), withdrawUserId))
                .orElseThrow(AuthException::oauthRequestInvalid);
        return oauthClient.fetchProfile(provider, request.getCode(), state.codeVerifier());
    }

    private void requireEnabled(OAuthProvider provider) {
        if (!properties.isEnabled(provider)) {
            throw AuthException.oauthUnavailable();
        }
    }

    private void link(User user, OAuthProfile profile) {
        socialAccountRepository.save(SocialAccount.builder()
                .user(user).provider(profile.provider()).providerUserId(profile.providerUserId()).build());
    }
}
