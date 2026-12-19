package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    @Mock UserRepository userRepository;
    @InjectMocks CustomUserDetailsService service;

    private User user(int tokenVersion) {
        User u = User.builder().username("alice").email("a@t.com").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(u, "id", 1L);
        ReflectionTestUtils.setField(u, "tokenVersion", tokenVersion);
        return u;
    }

    @Test
    @DisplayName("토큰 버전이 같으면 사용자 정보를 반환한다")
    void loadUserByAccessToken_sameVersion() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user(3)));

        CustomUserDetails details = service.loadUserByAccessToken(new JwtUtil.AccessTokenClaims(1L, 3));

        assertThat(details.getUserId()).isEqualTo(1L);
        assertThat(details.getTokenVersion()).isEqualTo(3);
    }

    @Test
    @DisplayName("loadUserByUsername은 회원의 이메일 인증 여부를 principal에 담는다")
    void loadUserByUsername_emailVerified() {
        User verified = user(0);
        ReflectionTestUtils.setField(verified, "emailVerified", true);
        given(userRepository.findByUsername("alice")).willReturn(Optional.of(verified));
        given(userRepository.findByUsername("bob")).willReturn(Optional.of(user(0)));

        assertThat(((CustomUserDetails) service.loadUserByUsername("alice")).isEmailVerified()).isTrue();
        assertThat(((CustomUserDetails) service.loadUserByUsername("bob")).isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("토큰 버전이 다르면 BadCredentialsException")
    void loadUserByAccessToken_differentVersion() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user(3)));

        assertThatThrownBy(() -> service.loadUserByAccessToken(new JwtUtil.AccessTokenClaims(1L, 2)))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("존재하지 않는 회원이면 UserException")
    void loadUserByAccessToken_notFound() {
        given(userRepository.findById(1L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadUserByAccessToken(new JwtUtil.AccessTokenClaims(1L, 0)))
                .isInstanceOf(UserException.class);
    }
}
