package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.constants.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 탈퇴 요청(DELETE /api/v1/users/{id}). 요청한 사람(본인, 관리자가 타인을 탈퇴시킬 때는 관리자 자신)의 현재 비밀번호를 받는다.
 * 필드가 하나라 기본 생성자로 역직렬화하는 형태(비final 필드)로 둔다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserWithdraw {

    @NotBlank(message = "현재 비밀번호를 입력해주세요.")
    @Size(max = PasswordPolicy.MAX_LENGTH, message = "비밀번호는 {max}자 이하로 입력해주세요.")
    private String currentPassword;

    @Builder
    public UserWithdraw(String currentPassword) {
        this.currentPassword = currentPassword;
    }
}
