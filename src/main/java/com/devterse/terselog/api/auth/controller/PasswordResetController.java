package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.PasswordResetConfirm;
import com.devterse.terselog.api.auth.dto.request.PasswordResetRequest;
import com.devterse.terselog.api.auth.service.PasswordResetService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.devterse.terselog.api.auth.constants.AuthCode.PASSWORD_RESET_REQUESTED;
import static com.devterse.terselog.api.auth.constants.AuthCode.PASSWORD_RESET_SUCCESS;

/**
 * 비밀번호 재설정(비밀번호를 잊은 회원). 로그인 없이 쓰는 공개 API다(/api/v1/auth/** 공개).
 */
@Tag(name = "인증")
@RestController
@RequiredArgsConstructor
@RequestMapping(AuthConstants.AUTH_BASE_PATH + "/password-reset")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    @PostMapping
    @Operation(summary = "비밀번호 재설정 메일 요청", description = "가입된 이메일이면 재설정 링크(유효 시간 제한, 한 번만 사용)를 메일로 보낸다. "
            + "가입 여부를 알려 주지 않도록 계정이 없어도 같은 200(a017)을 준다. 같은 IP·이메일의 요청이 많으면 429(a020), 메일 설정이 없으면 503(a021).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> request(@Valid @RequestBody PasswordResetRequest request, HttpServletRequest httpRequest) {
        // prod는 server.request.header.forwarded.strategy=web-server로 프록시 뒤의 실제 클라이언트 IP가 들어온다
        passwordResetService.request(request.getEmail(), httpRequest.getRemoteAddr());
        return ResponseDto.of(PASSWORD_RESET_REQUESTED).toResponseEntity();
    }

    @PostMapping("/confirm")
    @Operation(summary = "비밀번호 재설정", description = "메일 링크의 token과 새 비밀번호로 비밀번호를 바꾼다. 기존 Access/Refresh Token은 모두 무효가 된다. "
            + "토큰이 없거나 만료·사용됨이거나, 발급 뒤 세션이 무효화됐거나(비밀번호 변경·모든 기기 로그아웃 등) 이메일이 바뀌었으면 400(a018).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> confirm(@Valid @RequestBody PasswordResetConfirm request) {
        passwordResetService.confirm(request);
        return ResponseDto.of(PASSWORD_RESET_SUCCESS).toResponseEntity();
    }
}
