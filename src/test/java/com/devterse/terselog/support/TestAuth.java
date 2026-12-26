package com.devterse.terselog.support;

import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.user.constants.Role;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

/** 테스트용 인증 세팅 헬퍼. 테스트 종료 시 SecurityContextHolder.clearContext()로 정리한다. */
public final class TestAuth {

    private TestAuth() {
    }

    public static void login(Long userId, Role role) {
        CustomUserDetails details = CustomUserDetails.builder()
                .userId(userId)
                .email("user" + userId + "@t.com")
                .password("pw")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + role.name())))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
