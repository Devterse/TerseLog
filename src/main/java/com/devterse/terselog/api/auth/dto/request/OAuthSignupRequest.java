package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 소셜 로그인으로 처음 온 사람의 가입 완료 요청. 이메일은 signupToken에 들어 있어 따로 받지 않는다 */
@Getter
public class OAuthSignupRequest {

    // 가입 토큰(이메일 255자가 들어간 JWT, JwtUtil.createSignupToken)의 길이 상한
    private static final int SIGNUP_TOKEN_MAX_LENGTH = 2000;

    @NotBlank(message = "가입 정보가 없습니다.")
    @Size(max = SIGNUP_TOKEN_MAX_LENGTH, message = "가입 정보가 올바르지 않습니다.")
    private final String signupToken;

    @NotBlank(message = "닉네임을 입력해주세요.")
    @Pattern(regexp = User.NICKNAME_PATTERN, message = User.NICKNAME_PATTERN_MESSAGE)
    private final String nickname;

    @Builder
    public OAuthSignupRequest(String signupToken, String nickname) {
        this.signupToken = signupToken;
        this.nickname = nickname;
    }
}
