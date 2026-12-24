package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 이메일 인증 확인(메일 링크의 token) */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // 필드가 하나라 기본 생성자로 역직렬화한다(위임 생성자 오인 방지)
public class EmailVerificationConfirm {

    @NotBlank(message = "인증 토큰이 없습니다.")
    @Size(max = AuthConstants.ONE_TIME_TOKEN_MAX_LENGTH, message = "인증 토큰이 올바르지 않습니다.")
    private String token;

    @Builder
    public EmailVerificationConfirm(String token) {
        this.token = token;
    }
}
