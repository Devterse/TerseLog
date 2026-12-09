package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.user.exception.UserException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import static com.devterse.terselog.api.auth.constants.AuthCode.LOGIN_FAILURE;

public class CustomAuthenticationProvider implements AuthenticationProvider {

    /** 없는 계정에도 비밀번호 비교를 수행하기 위한 더미 평문. 해시는 생성 시 한 번 만든다. */
    private static final String DUMMY_PASSWORD = "userNotFoundPassword";

    private final CustomUserDetailsService customUserDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;

    public CustomAuthenticationProvider(CustomUserDetailsService customUserDetailsService, PasswordEncoder passwordEncoder) {
        this.customUserDetailsService = customUserDetailsService;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode(DUMMY_PASSWORD);
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String username = authentication.getName();
        String password = authentication.getCredentials().toString();

        UserDetails userDetails = findUser(username);

        // 계정이 없어도 더미 해시로 비교해 응답 시간과 응답 내용으로 계정 존재 여부가 드러나지 않게 한다
        String encodedPassword = userDetails == null ? dummyPasswordHash : userDetails.getPassword();
        boolean matches = passwordEncoder.matches(password, encodedPassword);
        if (userDetails == null || !matches) {
            throw new BadCredentialsException(LOGIN_FAILURE.getMessage());
        }

        return new UsernamePasswordAuthenticationToken(userDetails, password, userDetails.getAuthorities());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }

    private UserDetails findUser(String username) {
        try {
            return customUserDetailsService.loadUserByUsername(username);
        } catch (UserException e) {
            return null;
        }
    }

}
