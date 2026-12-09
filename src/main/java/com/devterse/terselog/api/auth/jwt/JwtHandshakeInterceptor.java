package com.devterse.terselog.api.auth.jwt;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.common.exception.CustomException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WebSocket 핸드셰이크 시 JWT를 검증한다. 유효하지 않거나(탈퇴 회원, 토큰 버전 불일치 포함) 없으면 연결을 거부(401)한다.
 * 토큰 위치: Authorization 헤더(모바일 앱) 또는 ?token=Bearer xxx 쿼리 파라미터(브라우저)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService customUserDetailsService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            return false;
        }
        HttpServletRequest httpRequest = servletRequest.getServletRequest();

        String value = httpRequest.getHeader(AuthConstants.AUTHORIZATION_HEADER);
        if (value == null || value.isBlank()) {
            value = httpRequest.getParameter(AuthConstants.TOKEN);
        }

        String token = JwtUtil.resolveBearer(value);
        try {
            if (token != null) {
                CustomUserDetails userDetails = customUserDetailsService.loadUserByAccessToken(jwtUtil.parseAccessToken(token));
                attributes.put(AuthConstants.USER_ID, userDetails.getUserId());
                attributes.put(AuthConstants.TOKEN_VERSION, userDetails.getTokenVersion());
                return true;
            }
        } catch (JwtException | CustomException | AuthenticationException e) {
            log.debug("WebSocket JWT 인증 실패: {}", e.getMessage());
        }
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {
    }
}
