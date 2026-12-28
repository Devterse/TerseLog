package com.devterse.terselog.api.common.security;

import com.devterse.terselog.support.TestAuth;

import com.devterse.terselog.api.user.constants.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.devterse.terselog.api.common.exception.CustomException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("common의 ADMIN 권한 이름은 auth가 만드는 권한(ROLE_ 접두사 + Role.ADMIN)과 같다")
    void adminAuthority_matchesAuthRoleFormat() {
        // common은 user·auth를 의존하지 않으므로 값을 따로 두고, 어긋나면 ADMIN 확인이 조용히 실패하지 않게 여기서 맞춘다
        assertThat(SecurityUtil.ADMIN_AUTHORITY)
                .isEqualTo(com.devterse.terselog.api.auth.service.CustomUserDetailsService.ROLE_PREFIX + Role.ADMIN.name());
    }

    @Test
    @DisplayName("인증 주체가 회원 형식이 아니면(익명 인증) getLoginUserId는 500이 아니라 a012로 거부한다")
    void getLoginUserId_anonymousPrincipal_unauthorized() {
        // given: 익명 인증(isAuthenticated()=true, principal은 문자열)
        loginAnonymous();

        // when & then
        assertThatThrownBy(SecurityUtil::getLoginUserId)
                .isInstanceOf(CustomException.class)
                .extracting(e -> ((CustomException) e).getCodeData())
                .isEqualTo(SecurityCode.UNAUTHORIZED_ACCESS);
    }

    @Test
    @DisplayName("익명 인증이면 findLoginUserId는 빈 값, isOwnerOrAdmin은 false")
    void anonymousPrincipal_optionalAndOwnerChecks() {
        // given
        loginAnonymous();

        // when & then
        assertThat(SecurityUtil.findLoginUserId()).isEmpty();
        assertThat(SecurityUtil.isOwnerOrAdmin(1L)).isFalse();
    }

    private void loginAnonymous() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
    }
}
