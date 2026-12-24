package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.common.exception.CustomException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Authorization 헤더의 JWT를 검증해 SecurityContext에 인증 정보를 저장한다.
 * 토큰이 없거나 유효하지 않으면 인증 없이 통과시키고, 인증이 필요한 요청은
 * Spring Security가 AuthenticationEntryPoint(401)로 처리한다.
 * 빈이 아니다: SecurityConfig가 new로 만들어 Security 체인에만 넣는다(빈이면 Boot가 서블릿 필터로도 자동 등록한다).
 */
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService customUserDetailsService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String token = JwtUtil.resolveBearer(request.getHeader(AuthConstants.AUTHORIZATION_HEADER));

        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                UserDetails userDetails = customUserDetailsService.loadUserByAccessToken(jwtUtil.parseAccessToken(token));

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | CustomException | AuthenticationException e) {
                // 만료/위조 토큰, 탈퇴한 사용자, 비밀번호 변경으로 무효화된 토큰 등: 인증 없이 진행
                // 그 외(DB 장애 등)는 401로 숨기지 않고 전파해 500으로 드러낸다
                log.debug("JWT 인증 실패: {}", e.getMessage());
            }
        }
        filterChain.doFilter(request, response);
    }
}
