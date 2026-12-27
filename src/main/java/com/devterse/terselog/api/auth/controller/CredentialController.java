package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.dto.request.UserWithdraw;
import com.devterse.terselog.api.auth.service.CredentialService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.devterse.terselog.api.user.constants.UserCode.USER_DELETED;
import static com.devterse.terselog.api.user.constants.UserCode.USER_PW_UPDATED;
import static com.devterse.terselog.api.user.constants.UserCode.USER_UPDATED;

/**
 * 비밀번호·계정(이메일) 변경과 탈퇴. 현재 비밀번호를 확인하는 자격 증명 관리라 auth에 두고, URL은 회원 아래 그대로 둔다.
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
        return ResponseDto.of(USER_PW_UPDATED).toResponseEntity();
    }

    // 계정(로그인에 쓰는 이메일) 변경
    @PatchMapping("/{id}/account")
    @Operation(summary = "계정(이메일) 변경", description = "본인 또는 ADMIN. 요청한 사람의 현재 비밀번호가 필요하다"
            + "(관리자가 타인을 바꿀 때는 관리자 자신의 비밀번호). 확인 시도는 비밀번호 변경과 함께 세고, 넘으면 429(u013). "
            + "현재 비밀번호가 틀리면 400(u009), 같은 이메일의 다른 회원이 있으면 409(u008). 이메일 인증이 필수인 설정에서 이메일을 바꾸면 새 주소로 인증 메일이 가고, 인증 전에는 다음 로그인이 403(a022)이다. 같은 IP의 하루 메일 요청 한도를 넘으면 429(a026).")
    public ResponseEntity<ResponseDto<Void>> changeAccount(@PathVariable Long id, @Valid @RequestBody AccountChange request,
                                                             HttpServletRequest httpRequest) {
        credentialService.changeAccount(id, request, httpRequest.getRemoteAddr());
        return ResponseDto.of(USER_UPDATED).toResponseEntity();
    }

    // 회원 탈퇴
    @DeleteMapping("/{id}")
    @Operation(summary = "회원 탈퇴", description = "본인 또는 ADMIN(아니면 403 a013). 본문 {\"currentPassword\"}로 요청한 사람의 현재 비밀번호가 필요하다"
            + "(관리자가 타인을 탈퇴시킬 때는 관리자 자신의 비밀번호). 본문이 없으면 400(1000), currentPassword가 비었거나 너무 길면 400(1001). "
            + "현재 비밀번호가 틀리면 400(u009)이고 상태는 바뀌지 않는다. 확인 시도는 비밀번호 변경·계정 변경과 함께 세고, 넘으면 일정 시간 동안 429(u013)이며 "
            + "처음 넘을 때 보안을 위해 모든 기기에서 로그아웃된다. 비밀번호 확인 뒤 대상이 없거나 이미 탈퇴했으면 404(u003), "
            + "마지막 활성 관리자는 탈퇴할 수 없다(409 u016). 탈퇴하면 회원 정보를 익명화하고 글·댓글은 \"탈퇴한 회원\" 이름으로 남기며, 기존 토큰은 모두 무효가 된다.")
    public ResponseEntity<ResponseDto<Void>> withdraw(@PathVariable Long id, @Valid @RequestBody UserWithdraw request) {
        credentialService.withdraw(id, request);
        return ResponseDto.of(USER_DELETED).toResponseEntity();
    }
}
