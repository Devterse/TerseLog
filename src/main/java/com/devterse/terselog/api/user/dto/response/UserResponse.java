package com.devterse.terselog.api.user.dto.response;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import lombok.Getter;

import java.util.Set;

@Getter
public class UserResponse {

    private final Long id;
    private final String email;
    private final String nickname;
    private final Set<Role> roles;
    private final boolean emailVerified;
    private final boolean hasPassword;   // 소셜 로그인으로만 가입했으면 false

    private UserResponse(User user) {
        this.id = user.getId();
        this.email = user.getEmail();
        this.nickname = user.getNickname();
        this.roles = Set.copyOf(user.getRoles());
        this.emailVerified = user.isEmailVerified();
        this.hasPassword = user.hasPassword();
    }

    public static UserResponse of(User user) {
        return new UserResponse(user);
    }
}
