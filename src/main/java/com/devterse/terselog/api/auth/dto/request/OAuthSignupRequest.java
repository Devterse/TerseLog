package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 소셜 로그인으로 처음 온 사람의 가입 완료 요청. 이메일은 signupToken에 들어 있어 따로 받지 않는다 */
@Getter
public class OAuthSignupRequest {

    @NotBlank(message = "가입 정보가 없습니다.")
    @Size(max = AuthConstants.OAUTH_SIGNUP_TOKEN_MAX_LENGTH, message = "가입 정보가 올바르지 않습니다.")
    private final String signupToken;

    @NotBlank(message = "닉네임을 입력해주세요.")
    @Pattern(regexp = User.NICKNAME_PATTERN, message = "닉네임은 한글·영문·숫자 2~20자로 입력해주세요.")
    private final String nickname;

    @Builder
    public OAuthSignupRequest(String signupToken, String nickname) {
        this.signupToken = signupToken;
        this.nickname = nickname;
    }
}
