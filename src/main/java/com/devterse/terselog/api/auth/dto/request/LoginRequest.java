package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

// 형식(Pattern)은 검증하지 않는다(규칙 도입 전 회원). 길이만 제한해 과도한 입력이 DB 조회·Redis 키로 쓰이지 않게 한다
@Getter
public class LoginRequest {

    @NotBlank(message = "username을 입력해주세요.")
    @Size(max = User.USERNAME_MAX_LENGTH, message = "username은 {max}자 이하로 입력해주세요.")
    private final String username;

    @NotBlank(message = "패스워드를 입력해주세요.")
    // 길이 상한만 둔다(과대 입력 차단). 비밀번호 규칙(8~64자) 도입 전에 64자 넘게 가입한 회원은 로그인할 수 없다
    @Size(max = User.PASSWORD_MAX_LENGTH, message = "패스워드는 {max}자 이하로 입력해주세요.")
    private final String password;

    @Builder
    public LoginRequest(String username, String password) {
        this.username = username;
        this.password = password;
    }
}
