package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 인증 메일 재발송 요청 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // 필드가 하나라 기본 생성자로 역직렬화한다(위임 생성자 오인 방지)
public class EmailVerificationRequest {

    @NotBlank(message = "이메일을 입력해주세요.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    @Size(max = User.EMAIL_MAX_LENGTH, message = "이메일은 {max}자 이하로 입력해주세요.")
    private String email;

    @Builder
    public EmailVerificationRequest(String email) {
        this.email = email;
    }
}
