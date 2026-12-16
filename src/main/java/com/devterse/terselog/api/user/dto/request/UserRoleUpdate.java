package com.devterse.terselog.api.user.dto.request;

import com.devterse.terselog.api.user.constants.Role;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 권한 변경 요청(ADMIN 전용 API, PATCH /api/v1/users/{id}/role).
 * CLAUDE.md "요청 DTO에 roles 등 권한 필드를 넣지 않는다"는 본인 정보 수정 DTO에 권한을 섞어 스스로 올리는 것(mass assignment)을
 * 막는 규칙이다. 이 DTO는 관리자가 다른 회원의 역할을 지정하는 전용 요청이라 그 예외이며, 권한·자기 변경 금지는 서버가 확인한다.
 * 필드가 하나라 CommentEdit와 같은 형태(기본 생성자로 역직렬화)로 둔다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserRoleUpdate {

    @NotNull(message = "권한을 입력해주세요.")
    private Role role;

    @Builder
    public UserRoleUpdate(Role role) {
        this.role = role;
    }
}
