package com.miniware.blog.api.auth.jwt;

import com.miniware.blog.api.auth.constants.AuthConstants;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtUtil jwtUtil;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Map<String, Object> attributes) throws Exception {

        if (request instanceof ServletServerHttpRequest servletRequest) {
            HttpServletRequest httpRequest = servletRequest.getServletRequest();

            // 1. Authorization 헤더 (모바일 앱용)
            String token = httpRequest.getHeader(AuthConstants.AUTHORIZATION_HEADER);

            // 2. 쿼리 파라미터 (웹 브라우저용)
            if (token == null || token.isBlank()) {
                token = httpRequest.getParameter(AuthConstants.TOKEN);
            }

            if (token != null && token.startsWith(AuthConstants.BEARER_PREFIX)) {
                String username = jwtUtil.extractUsername(token.substring(7));
                attributes.put(AuthConstants.USERNAME, username);
            }
        }

        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {

    }
}
