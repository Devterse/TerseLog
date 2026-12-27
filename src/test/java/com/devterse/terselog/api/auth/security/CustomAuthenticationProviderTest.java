package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.user.exception.UserException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomAuthenticationProviderTest {

    @Mock CustomUserDetailsService userDetailsService;
    @Mock PasswordEncoder passwordEncoder;
    CustomAuthenticationProvider provider;

    @BeforeEach
    void setUp() {
        given(passwordEncoder.encode(anyString())).willReturn("DUMMY_HASH");
        provider = new CustomAuthenticationProvider(userDetailsService, passwordEncoder);
    }

    private Authentication auth(String u, String p) {
        return new UsernamePasswordAuthenticationToken(u, p);
    }

    private CustomUserDetails details() {
        return CustomUserDetails.builder().userId(1L).email("alice").password("REAL_HASH")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
    }

    @Test
    @DisplayName("없는 계정이어도 더미 해시로 matches를 호출하고 BadCredentials가 난다")
    void unknownUser_stillMatches() {
        given(userDetailsService.loadUserByUsername("ghost")).willThrow(UserException.notFound());
        // 더미 해시가 우연히 일치하더라도 실패해야 한다
        given(passwordEncoder.matches("pw", "DUMMY_HASH")).willReturn(true);

        assertThatThrownBy(() -> provider.authenticate(auth("ghost", "pw")))
                .isInstanceOf(BadCredentialsException.class);
        verify(passwordEncoder).matches("pw", "DUMMY_HASH");
    }

    @Test
    @DisplayName("비밀번호가 틀리면 BadCredentials이고, 없는 계정과 메시지가 같다")
    void wrongPassword_sameMessage() {
        given(userDetailsService.loadUserByUsername("alice")).willReturn(details());
        given(userDetailsService.loadUserByUsername("ghost")).willThrow(UserException.notFound());
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(false);

        Throwable wrong = org.assertj.core.api.Assertions.catchThrowable(() -> provider.authenticate(auth("alice", "bad")));
        Throwable unknown = org.assertj.core.api.Assertions.catchThrowable(() -> provider.authenticate(auth("ghost", "bad")));

        assertThat(wrong).isInstanceOf(BadCredentialsException.class);
        assertThat(unknown).isInstanceOf(BadCredentialsException.class);
        assertThat(wrong.getMessage()).isEqualTo(unknown.getMessage());
        verify(passwordEncoder).matches("bad", "REAL_HASH");
    }

    @Test
    @DisplayName("비밀번호가 없는 회원(소셜 로그인 가입)도 더미 해시로 비교하고, 우연히 일치해도 BadCredentials다")
    void passwordlessUser_matchesDummy() {
        given(userDetailsService.loadUserByUsername("social")).willReturn(CustomUserDetails.builder().userId(2L).email("social")
                .password("").authorities(List.of()).build());
        given(passwordEncoder.matches("pw", "DUMMY_HASH")).willReturn(true);

        assertThatThrownBy(() -> provider.authenticate(auth("social", "pw"))).isInstanceOf(BadCredentialsException.class);
        verify(passwordEncoder).matches("pw", "DUMMY_HASH");
    }

    @Test
    @DisplayName("올바른 비밀번호면 인증 토큰을 반환한다")
    void success() {
        given(userDetailsService.loadUserByUsername("alice")).willReturn(details());
        given(passwordEncoder.matches("pw", "REAL_HASH")).willReturn(true);

        Authentication result = provider.authenticate(auth("alice", "pw"));

        assertThat(result.isAuthenticated()).isTrue();
        assertThat(((CustomUserDetails) result.getPrincipal()).getUserId()).isEqualTo(1L);
    }
}
