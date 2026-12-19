package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.service.CredentialService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.devterse.terselog.api.user.constants.UserCode.USER_PW_UPDATED;
import static com.devterse.terselog.api.user.constants.UserCode.USER_UPDATED;

/**
 * 비밀번호·계정(아이디·이메일) 변경. 현재 비밀번호를 확인하는 자격 증명 관리라 auth에 두고, URL은 회원 아래 그대로 둔다.
 */
@Tag(name = "인증")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class CredentialController {

    private final CredentialService credentialService;

    // 비밀번호 변경
    @PatchMapping("/{id}/password")
    @Operation(summary = "비밀번호 변경", description = "본인만. 변경하면 기존 Access/Refresh Token이 모두 무효가 된다. "
            + "현재 비밀번호가 틀리면 400(u009). 현재 비밀번호 확인 시도는 계정 변경과 함께 세고, 넘으면 일정 시간 동안 429(u013)이며 "
            + "처음 넘을 때 보안을 위해 모든 기기에서 로그아웃된다(횟수·기간은 서버 설정).")
    public ResponseEntity<ResponseDto<Void>> changePassword(@PathVariable Long id, @Valid @RequestBody PasswordChange request) {
        credentialService.changePassword(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_PW_UPDATED));
    }

    // 계정(로그인 아이디·이메일) 변경
    @PatchMapping("/{id}/account")
    @Operation(summary = "계정(아이디·이메일) 변경", description = "본인 또는 ADMIN. 요청한 사람의 현재 비밀번호가 필요하다"
            + "(관리자가 타인을 바꿀 때는 관리자 자신의 비밀번호). 확인 시도는 비밀번호 변경과 함께 세고, 넘으면 429(u013). "
            + "현재 비밀번호가 틀리면 400(u009), 같은 아이디·이메일의 다른 회원이 있으면 409(u008). 이메일 인증이 필수인 설정에서 이메일을 바꾸면 새 주소로 인증 메일이 가고, 인증 전에는 다음 로그인이 403(a022)이다.")
    public ResponseEntity<ResponseDto<Void>> changeAccount(@PathVariable Long id, @Valid @RequestBody AccountChange request) {
        credentialService.changeAccount(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_UPDATED));
    }
}
