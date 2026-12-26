package com.devterse.terselog.api.common.security;

import lombok.Builder;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;

public class CustomUserDetails implements UserDetails {

    @Getter
    private final Long userId;
    private final String email;
    private final String password;
    private final Collection<? extends GrantedAuthority> authorities;
    @Getter
    private final int tokenVersion;
    /**
     * 이메일 인증 여부. 로그인이 비밀번호 비교에 쓴 같은 조회 결과로 미인증 거부를 판단하는 데 쓴다(회원을 다시 조회하지 않게).
     * 토큰 인증(JWT 필터)은 이 값을 보지 않는다(이메일 변경 뒤에도 현재 세션은 유지).
     */
    @Getter
    private final boolean emailVerified;

    @Builder
    public CustomUserDetails(Long userId, String email, String password, Collection<? extends GrantedAuthority> authorities,
                             int tokenVersion, boolean emailVerified) {
        this.userId = userId;
        this.email = email;
        this.password = password;
        this.authorities = authorities;
        this.tokenVersion = tokenVersion;
        this.emailVerified = emailVerified;
    }

    /** Spring Security가 부르는 로그인 이름. 이 프로젝트에서는 이메일이다 */
    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }
}
