package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.dto.request.ChangePassword;
import com.devterse.terselog.api.auth.service.PasswordChangeService;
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

/**
 * 비밀번호 변경. 자격 증명 관리라 auth에 두고, URL은 회원 아래 그대로 둔다.
 */
@Tag(name = "인증")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class PasswordController {

    private final PasswordChangeService passwordChangeService;

    // 비밀번호 변경
    @PatchMapping("/{id}/password")
    @Operation(summary = "비밀번호 변경", description = "본인만. 변경하면 기존 Access/Refresh Token이 모두 무효가 된다.")
    public ResponseEntity<ResponseDto<Void>> changePassword(@PathVariable Long id, @Valid @RequestBody ChangePassword request) {
        passwordChangeService.changePassword(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_PW_UPDATED));
    }
}
