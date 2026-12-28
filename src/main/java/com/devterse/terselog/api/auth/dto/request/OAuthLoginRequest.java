package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

/** 구글·GitHub에서 돌아온 주소의 code와 state. 로그인과 탈퇴 확인이 함께 쓴다 */
@Getter
public class OAuthLoginRequest {

    // 구글·GitHub가 주는 코드의 길이 상한(여유값)
    private static final int CODE_MAX_LENGTH = 2000;

    @NotBlank(message = "로그인 코드가 없습니다.")
    @Size(max = CODE_MAX_LENGTH, message = "로그인 코드가 올바르지 않습니다.")
    private final String code;

    @NotBlank(message = "로그인 요청 값이 없습니다.")
    @Size(max = AuthConstants.ONE_TIME_TOKEN_MAX_LENGTH, message = "로그인 요청 값이 올바르지 않습니다.")
    private final String state;

    @Builder
    public OAuthLoginRequest(String code, String state) {
        this.code = code;
        this.state = state;
    }
}
