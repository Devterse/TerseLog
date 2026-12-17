package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.dto.request.BcryptMaxBytes;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 비밀번호 재설정 확인: 메일 링크의 토큰과 새 비밀번호 */
@Getter
public class PasswordResetConfirm {

    // 서버가 만드는 토큰은 43자(Base64URL 256비트). 긴 값으로 해시 계산을 부풀리지 못하게 상한만 둔다
    static final int TOKEN_MAX_LENGTH = 100;

    @NotBlank(message = "재설정 토큰이 없습니다.")
    @Size(max = TOKEN_MAX_LENGTH, message = "재설정 토큰이 올바르지 않습니다.")
    private final String token;

    @NotBlank(message = "새 비밀번호를 입력해주세요.")
    @Size(min = User.PASSWORD_MIN_LENGTH, max = User.PASSWORD_MAX_LENGTH, message = "비밀번호는 {min}자 이상 {max}자 이하로 입력해주세요.")
    @BcryptMaxBytes
    private final String newPassword;

    @Builder
    public PasswordResetConfirm(String token, String newPassword) {
        this.token = token;
        this.newPassword = newPassword;
    }
}
