package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.dto.request.BcryptMaxBytes;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class ChangePassword {

    @NotBlank(message = "현재 비밀번호를 입력해주세요.")
    @Size(max = User.PASSWORD_MAX_LENGTH, message = "비밀번호는 {max}자 이하로 입력해주세요.")
    private final String currentPassword;

    @NotBlank(message = "새 비밀번호를 입력해주세요.")
    @Size(min = User.PASSWORD_MIN_LENGTH, max = User.PASSWORD_MAX_LENGTH, message = "비밀번호는 {min}자 이상 {max}자 이하로 입력해주세요.")
    @BcryptMaxBytes
    private final String newPassword;

    @Builder
    public ChangePassword(String currentPassword, String newPassword) {
        this.currentPassword = currentPassword;
        this.newPassword = newPassword;
    }
}
