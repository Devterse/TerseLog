package com.devterse.terselog.api.auth.exception;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthExceptionHandlerTest {

    @RestController
    static class DummyController {
        @PostMapping("/login")
        public void login() {
            throw new BadCredentialsException("secret-detail");
        }
    }

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        // 공통 처리기를 먼저 등록해도 우선순위가 높은 인증 처리기가 먼저 적용되는지 함께 확인한다
        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .setControllerAdvice(new GlobalExceptionHandler(), new AuthExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("로그인 실패(BadCredentials)면 공통 처리기(500)가 아니라 401, 코드 a001이고 예외 메시지를 노출하지 않는다")
    void badCredentials_401() throws Exception {
        // when & then
        mockMvc.perform(post("/login"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("a001"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }
}
