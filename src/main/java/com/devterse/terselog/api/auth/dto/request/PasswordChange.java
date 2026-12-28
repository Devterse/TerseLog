package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.constants.PasswordPolicy;
import com.devterse.terselog.api.user.validation.BcryptMaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class PasswordChange {

    @NotBlank(message = "현재 비밀번호를 입력해주세요.")
    @Size(max = PasswordPolicy.MAX_LENGTH, message = "비밀번호는 {max}자 이하로 입력해주세요.")
    private final String currentPassword;

    @NotBlank(message = "새 비밀번호를 입력해주세요.")
    @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH, message = "비밀번호는 {min}자 이상 {max}자 이하로 입력해주세요.")
    @BcryptMaxBytes
    private final String newPassword;

    @Builder
    public PasswordChange(String currentPassword, String newPassword) {
        this.currentPassword = currentPassword;
        this.newPassword = newPassword;
    }
}
