package com.devterse.terselog.api.auth.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityErrorHandlerTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final SecurityErrorHandler handler = new SecurityErrorHandler(objectMapper);

    @Test
    @DisplayName("인증 실패는 401과 a009 ResponseDto JSON을 UTF-8로 응답한다")
    void commence_returns401() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        handler.commence(request, response, new BadCredentialsException("secret-detail"));

        // then
        JsonNode body = objectMapper.readTree(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("code").asString()).isEqualTo("a009");
        assertThat(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("secret-detail");
    }

    @Test
    @DisplayName("접근 거부는 403과 a013 ResponseDto JSON을 응답한다")
    void handle_returns403() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/api/v1/boards/1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        handler.handle(request, response, new AccessDeniedException("secret-detail"));

        // then
        JsonNode body = objectMapper.readTree(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(body.get("status").asInt()).isEqualTo(403);
        assertThat(body.get("code").asString()).isEqualTo("a013");
        assertThat(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("secret-detail");
    }
}
