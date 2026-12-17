package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/**
 * 계정(로그인 아이디·이메일) 변경 요청. 요청한 사람(본인, 관리자가 타인을 바꿀 때는 관리자 자신)의 현재 비밀번호를 함께 받는다.
 */
@Getter
public class AccountChange {

    @NotBlank(message = "현재 비밀번호를 입력해주세요.")
    @Size(max = User.PASSWORD_MAX_LENGTH, message = "비밀번호는 {max}자 이하로 입력해주세요.")
    private final String currentPassword;

    @NotBlank(message = "아이디를 입력해주세요.")
    @Pattern(regexp = User.USERNAME_PATTERN, message = "아이디는 영문 소문자·숫자·밑줄(_) 4~20자로 입력해주세요.")
    private final String username;

    @NotBlank(message = "이메일을 입력해주세요.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    @Size(max = User.EMAIL_MAX_LENGTH, message = "이메일은 {max}자 이하로 입력해주세요.")
    private final String email;

    @Builder
    public AccountChange(String currentPassword, String username, String email) {
        this.currentPassword = currentPassword;
        this.username = username;
        this.email = email;
    }
}
