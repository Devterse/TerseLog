package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.dto.request.EmailVerificationConfirm;
import com.devterse.terselog.api.auth.dto.request.EmailVerificationRequest;
import com.devterse.terselog.api.auth.service.EmailVerificationService;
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

import static com.devterse.terselog.api.auth.constants.AuthCode.EMAIL_VERIFICATION_REQUESTED;
import static com.devterse.terselog.api.auth.constants.AuthCode.EMAIL_VERIFIED;

/**
 * 가입 이메일 인증. 인증 전에는 로그인할 수 없으므로 로그인 없이 쓰는 공개 API다(/api/v1/auth/** 공개).
 */
@Tag(name = "인증")
@RestController
@RequiredArgsConstructor
@RequestMapping(AuthConstants.AUTH_BASE_PATH + "/email-verification")
public class EmailVerificationController {

    private final EmailVerificationService emailVerificationService;

    @PostMapping
    @Operation(summary = "인증 메일 재발송", description = "인증이 필요한 계정이면 인증 링크(유효 시간 제한, 한 번만 사용)를 다시 보낸다. "
            + "가입 여부를 알려 주지 않도록 계정이 없거나 이미 인증했어도 같은 200(a023)을 준다. 같은 IP·이메일의 요청이 많으면 429(a026), 메일 설정이 없으면 503(a027).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> resend(@Valid @RequestBody EmailVerificationRequest request, HttpServletRequest httpRequest) {
        emailVerificationService.resend(request.getEmail(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok(ResponseDto.of(EMAIL_VERIFICATION_REQUESTED));
    }

    @PostMapping("/confirm")
    @Operation(summary = "이메일 인증", description = "메일 링크의 token으로 이메일을 인증한다. 토큰이 없거나 만료·사용됨·발급 뒤 이메일을 바꿨으면 400(a025).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> confirm(@Valid @RequestBody EmailVerificationConfirm request) {
        emailVerificationService.confirm(request.getToken());
        return ResponseEntity.ok(ResponseDto.of(EMAIL_VERIFIED));
    }
}
