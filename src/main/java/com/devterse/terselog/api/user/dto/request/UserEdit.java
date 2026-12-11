package com.devterse.terselog.api.user.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/**
 * 사용자 정보 수정 요청. 권한(roles)은 사용자가 직접 변경할 수 없으므로 포함하지 않는다.
 */
@Getter
public class UserEdit {

    @NotBlank(message = "아이디를 입력해주세요.")
    @Pattern(regexp = User.USERNAME_PATTERN, message = "아이디는 영문 소문자·숫자·밑줄(_) 4~20자로 입력해주세요.")
    private final String username;

    @NotBlank(message = "이메일을 입력해주세요.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    @Size(max = User.EMAIL_MAX_LENGTH, message = "이메일은 {max}자 이하로 입력해주세요.")
    private final String email;

    @NotBlank(message = "닉네임을 입력해주세요.")
    @Pattern(regexp = User.NICKNAME_PATTERN, message = "닉네임은 한글·영문·숫자 2~20자로 입력해주세요.")
    private final String nickname;

    @Builder
    public UserEdit(String username, String email, String nickname) {
        this.username = username;
        this.email = email;
        this.nickname = nickname;
    }
}
