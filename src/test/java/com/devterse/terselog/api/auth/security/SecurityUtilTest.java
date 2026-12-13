package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.support.TestAuth;

import com.devterse.terselog.api.user.constants.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityUtilTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("본인이면 isOwnerOrAdmin은 true")
    void isOwnerOrAdmin_owner() {
        TestAuth.login(1L, Role.USER);
        assertThat(SecurityUtil.isOwnerOrAdmin(1L)).isTrue();
    }

    @Test
    @DisplayName("ADMIN이면 타인 리소스여도 true")
    void isOwnerOrAdmin_admin() {
        TestAuth.login(9L, Role.ADMIN);
        assertThat(SecurityUtil.isOwnerOrAdmin(1L)).isTrue();
    }

    @Test
    @DisplayName("타인 USER이면 false")
    void isOwnerOrAdmin_otherUser() {
        TestAuth.login(2L, Role.USER);
        assertThat(SecurityUtil.isOwnerOrAdmin(1L)).isFalse();
    }

    @Test
    @DisplayName("미인증이면 false")
    void isOwnerOrAdmin_unauthenticated() {
        assertThat(SecurityUtil.isOwnerOrAdmin(1L)).isFalse();
    }
}
