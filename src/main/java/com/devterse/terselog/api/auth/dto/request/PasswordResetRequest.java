package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 비밀번호 재설정 메일 요청 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // 필드가 하나라 UserRoleUpdate와 같은 형태(기본 생성자로 역직렬화)로 둔다
public class PasswordResetRequest {

    @NotBlank(message = "이메일을 입력해주세요.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    @Size(max = User.EMAIL_MAX_LENGTH, message = "이메일은 {max}자 이하로 입력해주세요.")
    private String email;

    @Builder
    public PasswordResetRequest(String email) {
        this.email = email;
    }
}
