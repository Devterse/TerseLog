package com.devterse.terselog.api.auth.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 구글·GitHub 키가 없을 때(기본 설정, 키를 받기 전의 운영 서버). */
@SpringBootTest
@AutoConfigureMockMvc
class OAuthDisabledDbTest {

    @Autowired MockMvc mockMvc;

    @Test
    @DisplayName("키가 없으면 제공자 목록이 비고 시작은 503(a036)이다")
    void disabled() throws Exception {
        mockMvc.perform(get("/api/v1/auth/oauth/providers")).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(post("/api/v1/auth/oauth/google/start")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("a036"));
    }

    @Test
    @DisplayName("지원하지 않는 제공자는 404(1002)다")
    void unknownProvider() throws Exception {
        mockMvc.perform(post("/api/v1/auth/oauth/naver/start")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("1002"));
    }
}
