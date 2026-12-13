package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.dto.ResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static com.devterse.terselog.api.common.security.SecurityCode.ACCESS_DENIED;
import static com.devterse.terselog.api.auth.constants.AuthCode.TOKEN_INVALID;

/** Security 필터 단계의 인증 실패(401)·접근 거부(403)를 ResponseDto JSON으로 응답한다 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex) throws IOException {
        log.debug("인증 실패(401): uri={}, reason={}", request.getRequestURI(), ex.getMessage());
        write(response, TOKEN_INVALID);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) throws IOException {
        log.warn("접근 거부(403): uri={}, reason={}", request.getRequestURI(), ex.getMessage());
        write(response, ACCESS_DENIED);
    }

    private void write(HttpServletResponse response, CodeData code) throws IOException {
        response.setStatus(code.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(ResponseDto.of(code)));
    }
}
