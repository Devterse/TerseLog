package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Service;

import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    /** Spring Security 권한 접두사 */
    public static final String ROLE_PREFIX = "ROLE_";

    private final UserRepository userRepository;

    /**
     * 로그인(AuthenticationProvider)용. Spring Security의 username 자리에 이메일을 받아 회원을 조회한다.
     */
    @Override
    public UserDetails loadUserByUsername(String email) {
        return toUserDetails(userRepository.findByEmail(email).orElseThrow(UserException::notFound));
    }

    /**
     * Refresh 갱신(AuthService)용. 이메일은 바뀔 수 있으므로 변하지 않는 userId로 조회한다.
     */
    public CustomUserDetails loadUserById(Long userId) {
        return toUserDetails(userRepository.findById(userId).orElseThrow(UserException::notFound));
    }

    /**
     * Access Token 인증(JWT 필터)용. 토큰의 버전이 회원의 현재 버전과 다르면
     * (비밀번호 변경 등으로 무효화된 토큰) 거부한다.
     */
    public CustomUserDetails loadUserByAccessToken(JwtUtil.AccessTokenClaims claims) {
        CustomUserDetails userDetails = loadUserById(claims.userId());
        if (userDetails.getTokenVersion() != claims.tokenVersion()) {
            throw new BadCredentialsException("토큰 버전이 일치하지 않습니다.");
        }
        return userDetails;
    }

    // 탈퇴 회원은 없는 회원과 같게 처리한다(로그인·토큰 인증·토큰 갱신 모두 거부)
    private CustomUserDetails toUserDetails(User user) {
        if (user.isDeleted()) {
            throw UserException.notFound();
        }
        return CustomUserDetails.builder()
                .userId(user.getId())
                .email(user.getEmail())
                .password(user.getPassword())
                .tokenVersion(user.getTokenVersion())
                .emailVerified(user.isEmailVerified())
                .authorities(user.getRoles().stream()
                        .map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role.name()))
                        .collect(Collectors.toSet()))
                .build();
    }

}
