package com.devterse.terselog.api.user.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 프로필(닉네임) 수정 요청. 권한(roles)은 사용자가 직접 변경할 수 없으므로 포함하지 않는다.
 * 아이디·이메일은 현재 비밀번호 확인이 필요해 auth의 계정 변경({@code PATCH /api/v1/users/{id}/account})에서 바꾼다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // 필드가 하나라 UserRoleUpdate와 같은 형태(기본 생성자로 역직렬화)로 둔다
public class UserEdit {

    @NotBlank(message = "닉네임을 입력해주세요.")
    @Pattern(regexp = User.NICKNAME_PATTERN, message = "닉네임은 한글·영문·숫자 2~20자로 입력해주세요.")
    private String nickname;

    @Builder
    public UserEdit(String nickname) {
        this.nickname = nickname;
    }
}
