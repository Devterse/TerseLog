package com.devterse.terselog.api.auth.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.Parameter;
import com.devterse.terselog.api.auth.dto.request.LoginRequest;
import com.devterse.terselog.api.auth.dto.response.AuthResponse;
import com.devterse.terselog.api.auth.service.AuthService;
import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.common.dto.ResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.auth.constants.AuthCode.*;

@Tag(name = "인증", description = "로그인, 토큰 갱신, 로그아웃")
@RestController
@RequiredArgsConstructor
@RequestMapping(AuthConstants.AUTH_BASE_PATH)
public class AuthController {

    private final AuthService authService;

    //로그인
    @PostMapping("/login")
    @Operation(summary = "로그인", description = "Access Token은 응답 본문으로, Refresh Token은 HttpOnly 쿠키로 발급한다. 같은 IP에서 같은 아이디로 정해진 횟수를 넘게 시도하거나, 같은 IP의 전체 실패가 정해진 횟수를 넘으면 일정 시간 동안 429(a014)로 거부한다(횟수·기간은 서버 설정). "
            + "아이디·비밀번호가 틀리면 계정 유무와 관계없이 401(a001). 비밀번호가 맞았지만 이메일을 인증하지 않은 회원은 403(a022)이니 "
            + "인증 메일의 링크를 열거나 인증 메일 재발송을 요청한다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<AuthResponse>> login(@Valid @RequestBody LoginRequest request,
                                                           HttpServletRequest httpRequest, HttpServletResponse response) {
        // prod는 server.request.header.forwarded.strategy=web-server로 프록시 뒤의 실제 클라이언트 IP가 들어온다
        AuthResponse authResponse = authService.login(request, httpRequest.getRemoteAddr(), response);
        return ResponseDto.of(LOGIN_SUCCESS, authResponse).toResponseEntity();
    }

    //Refresh Token을 사용해 Access Token 갱신
    @PostMapping("/refresh")
    @Operation(summary = "Access Token 갱신", description = "Refresh Token 쿠키로 새 토큰을 발급하고 기존 Refresh Token은 폐기한다(로테이션). 비밀번호가 바뀌었거나 최초 로그인 후 최대 유지 기간이 지났으면 401. 폐기 직후 짧은 시간(서버 설정) 안에 같은 토큰이 다시 오면 응답을 못 받은 것으로 보고 새로 발급하며(200), 그 뒤에 다시 쓰이면 그 회원의 모든 세션(Access Token 포함)을 무효화하고 401(a015). 401이면 Refresh 쿠키를 지우는 Set-Cookie를 함께 보낸다(폐기 직후의 재사용을 거부한 경우는 제외).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<AuthResponse>> refreshToken(
            @Parameter(hidden = true) @CookieValue(value = AuthConstants.REFRESH_TOKEN, required = false) String refreshToken,
            HttpServletResponse response) {
        AuthResponse authResponse = authService.refreshAccessToken(refreshToken, response);
        return ResponseDto.of(ACCESS_TOKEN_SUCCESS, authResponse).toResponseEntity();
    }

    //로그아웃
    @PostMapping("/logout")
    @Operation(summary = "로그아웃", description = "Refresh Token을 폐기하고 쿠키를 지운다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> logout(
            @Parameter(hidden = true) @CookieValue(value = AuthConstants.REFRESH_TOKEN, required = false) String refreshToken,
            HttpServletResponse response) {
        authService.logout(refreshToken, response);
        return ResponseDto.of(LOGOUT_SUCCESS).toResponseEntity();
    }

    //모든 기기에서 로그아웃
    @PostMapping("/logout-all")
    @Operation(summary = "모든 기기에서 로그아웃", description = "로그인 필요. 이 회원의 모든 Access·Refresh Token(이 요청의 토큰 포함)을 무효화하고 이 기기의 Refresh 쿠키를 지운다. "
            + "다른 기기도 다음 요청부터 401이 되어 다시 로그인해야 한다.")
    public ResponseEntity<ResponseDto<Void>> logoutAll(HttpServletResponse response) {
        authService.logoutAll(response);
        return ResponseDto.of(LOGOUT_ALL_SUCCESS).toResponseEntity();
    }

}
