package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** 실제 필터 체인을 거친 응답의 X-Trace-Id 헤더와 본문 traceId가 같은지 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
class TraceIdResponseDbTest {

    @Autowired MockMvc mockMvc;

    private void assertHeaderEqualsBody(MockHttpServletRequestBuilder request, int status) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        String header = result.getResponse().getHeader("X-Trace-Id");

        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(header).matches("[0-9a-f]{32}");
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("\"traceId\":\"" + header + "\"");
    }

    @Test
    @DisplayName("200 응답: 헤더와 본문 traceId가 같다")
    void ok() throws Exception {
        assertHeaderEqualsBody(get("/api/v1/boards"), 200);
    }

    @Test
    @DisplayName("401 응답(SecurityErrorHandler): 헤더와 본문 traceId가 같다")
    void unauthorized() throws Exception {
        assertHeaderEqualsBody(get("/api/v1/users/me"), 401);
    }

    @Test
    @DisplayName("400 응답(타입 변환 실패): 헤더와 본문 traceId가 같다")
    void badRequest() throws Exception {
        assertHeaderEqualsBody(get("/api/v1/boards/1/posts").param("page", "abc"), 400);
    }

    @Test
    @DisplayName("404 응답(없는 게시글): 헤더와 본문 traceId가 같다")
    void notFound() throws Exception {
        assertHeaderEqualsBody(get("/api/v1/posts/999999999"), 404);
    }

    @Test
    @DisplayName("요청이 보낸 X-Trace-Id는 무시된다")
    void incomingIgnored() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/boards").header("X-Trace-Id", "attacker-id")).andReturn();

        String header = result.getResponse().getHeader("X-Trace-Id");
        assertThat(header).isNotEqualTo("attacker-id").matches("[0-9a-f]{32}");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("attacker-id");
    }

    @Test
    @DisplayName("CORS 응답은 X-Trace-Id를 Access-Control-Expose-Headers로 노출한다")
    void corsExposesHeader() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/boards").header("Origin", "http://localhost:5173")).andReturn();

        assertThat(result.getResponse().getHeader("Access-Control-Expose-Headers")).contains("X-Trace-Id");
    }
}
