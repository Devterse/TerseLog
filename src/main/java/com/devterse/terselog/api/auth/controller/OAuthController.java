package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.dto.request.OAuthLoginRequest;
import com.devterse.terselog.api.auth.dto.request.OAuthSignupRequest;
import com.devterse.terselog.api.auth.dto.response.AuthResponse;
import com.devterse.terselog.api.auth.dto.response.OAuthLoginResponse;
import com.devterse.terselog.api.auth.dto.response.OAuthStartResponse;
import com.devterse.terselog.api.auth.service.OAuthService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.auth.constants.AuthCode.*;
import static com.devterse.terselog.api.user.constants.UserCode.USER_DELETED;

/**
 * 구글·GitHub 로그인. accounts와 withdraw만 로그인이 필요하고(SecurityConfig) 나머지는 공개다.
 */
@Tag(name = "소셜 로그인", description = "구글·GitHub 로그인. provider는 google 또는 github")
@RestController
@RequiredArgsConstructor
@RequestMapping(AuthConstants.OAUTH_BASE_PATH)
public class OAuthController {

    private final OAuthService oauthService;

    @GetMapping("/providers")
    @Operation(summary = "쓸 수 있는 소셜 로그인", description = "서버에 키가 설정된 제공자 목록. 비어 있으면 버튼을 보여 주지 않는다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<List<OAuthProvider>>> getProviders() {
        return ResponseDto.of(OAUTH_PROVIDERS_RETRIEVED, oauthService.getProviders()).toResponseEntity();
    }

    @GetMapping("/accounts")
    @Operation(summary = "내 계정에 연결된 소셜 로그인")
    public ResponseEntity<ResponseDto<List<OAuthProvider>>> getLinkedProviders() {
        return ResponseDto.of(OAUTH_PROVIDERS_RETRIEVED, oauthService.getLinkedProviders()).toResponseEntity();
    }

    @PostMapping("/{provider}/start")
    @Operation(summary = "소셜 로그인 시작", description = "브라우저를 보낼 로그인 화면 주소를 준다. 확인용 값을 HttpOnly 쿠키로도 심으므로 "
            + "같은 브라우저에서 끝내야 한다. 키가 없는 제공자는 503(a036), 같은 IP의 요청이 많으면 429(a037).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<OAuthStartResponse>> startLogin(@PathVariable String provider, HttpServletRequest httpRequest,
                                                                      HttpServletResponse response) {
        return ResponseDto.of(OAUTH_STARTED, oauthService.startLogin(OAuthProvider.fromPath(provider), httpRequest.getRemoteAddr(), response))
                .toResponseEntity();
    }

    @PostMapping("/{provider}/login")
    @Operation(summary = "소셜 로그인", description = "돌아온 주소의 code와 state로 로그인한다. 연결된 회원이거나, 같은 이메일을 이미 인증한 회원이면(자동으로 연결) "
            + "accessToken과 Refresh 쿠키를 준다(200 a000). 처음이면 signupToken과 email을 주고(200 a030) 닉네임을 받아 /signup을 부른다. "
            + "요청이 만료됐거나 이 브라우저가 시작하지 않았으면 400(a032), 제공자가 확인한 이메일이 없으면 400(a033), 같은 이메일의 회원이 이메일을 인증하지 않았으면 "
            + "409(a034), 연결된 회원이 바꾼 이메일을 인증하지 않았으면 403(a022), 제공자와 통신하지 못하면 503(a036).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<OAuthLoginResponse>> login(
            @PathVariable String provider, @Valid @RequestBody OAuthLoginRequest request,
            @Parameter(hidden = true) @CookieValue(value = AuthConstants.OAUTH_STATE, required = false) String stateCookie,
            HttpServletResponse response) {
        OAuthLoginResponse result = oauthService.login(OAuthProvider.fromPath(provider), request, stateCookie, response);
        return ResponseDto.of(result.getAccessToken() == null ? OAUTH_SIGNUP_REQUIRED : LOGIN_SUCCESS, result).toResponseEntity();
    }

    @PostMapping("/signup")
    @Operation(summary = "소셜 로그인 가입", description = "signupToken과 닉네임으로 비밀번호 없는 회원을 만들고 로그인한다. 토큰이 만료됐으면 400(a035), "
            + "닉네임 중복 409(u012)·사용할 수 없는 닉네임 400(u018)이면 같은 토큰으로 다시 부를 수 있다. 가입 횟수 제한은 회원가입과 함께 센다(429 u017).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<AuthResponse>> signup(@Valid @RequestBody OAuthSignupRequest request, HttpServletRequest httpRequest,
                                                            HttpServletResponse response) {
        return ResponseDto.of(OAUTH_SIGNUP_SUCCESS, oauthService.signup(request, httpRequest.getRemoteAddr(), response)).toResponseEntity();
    }

    @PostMapping("/{provider}/withdraw/start")
    @Operation(summary = "소셜 확인 탈퇴 시작", description = "비밀번호가 없는 회원이 탈퇴 전에 본인임을 확인받을 화면 주소를 준다. 이 state로는 로그인할 수 없다.")
    public ResponseEntity<ResponseDto<OAuthStartResponse>> startWithdraw(@PathVariable String provider, HttpServletRequest httpRequest,
                                                                         HttpServletResponse response) {
        return ResponseDto.of(OAUTH_STARTED, oauthService.startWithdraw(OAuthProvider.fromPath(provider), httpRequest.getRemoteAddr(), response))
                .toResponseEntity();
    }

    @PostMapping("/{provider}/withdraw")
    @Operation(summary = "소셜 확인 탈퇴", description = "연결된 구글·GitHub 계정임을 확인하고 탈퇴한다(되돌릴 수 없음, 200 u006). 연결되지 않은 계정이면 403(a038), "
            + "마지막 관리자면 409(u016).")
    public ResponseEntity<ResponseDto<Void>> withdraw(
            @PathVariable String provider, @Valid @RequestBody OAuthLoginRequest request,
            @Parameter(hidden = true) @CookieValue(value = AuthConstants.OAUTH_STATE, required = false) String stateCookie) {
        oauthService.withdraw(OAuthProvider.fromPath(provider), request, stateCookie);
        return ResponseDto.of(USER_DELETED).toResponseEntity();
    }
}
