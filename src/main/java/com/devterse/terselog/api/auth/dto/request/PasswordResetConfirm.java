package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.user.constants.PasswordPolicy;
import com.devterse.terselog.api.user.validation.BcryptMaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 비밀번호 재설정 확인: 메일 링크의 토큰과 새 비밀번호 */
@Getter
public class PasswordResetConfirm {

    @NotBlank(message = "재설정 토큰이 없습니다.")
    @Size(max = AuthConstants.ONE_TIME_TOKEN_MAX_LENGTH, message = "재설정 토큰이 올바르지 않습니다.")
    private final String token;

    @NotBlank(message = "새 비밀번호를 입력해주세요.")
    @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH, message = "비밀번호는 {min}자 이상 {max}자 이하로 입력해주세요.")
    @BcryptMaxBytes
    private final String newPassword;

    @Builder
    public PasswordResetConfirm(String token, String newPassword) {
        this.token = token;
        this.newPassword = newPassword;
    }
}
