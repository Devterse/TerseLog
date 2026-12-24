package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API 문서(springdoc)가 만들어지는지 확인한다. 전체 컨텍스트를 띄우므로 테스트 전용 MariaDB·Redis가 필요하다. */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiDocsDbTest {

    @Autowired MockMvc mockMvc;

    @Test
    @DisplayName("OpenAPI 문서는 인증 없이 열리고 Bearer JWT 인증 방식이 등록돼 있다")
    void apiDocs_publicWithBearerScheme() throws Exception {
        // when, then
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes", hasKey(OpenApiConfig.BEARER_AUTH)))
                .andExpect(jsonPath("$.security[0]", hasKey(OpenApiConfig.BEARER_AUTH)));
    }

    @Test
    @DisplayName("공개 API는 인증 요구가 비어 있고, 인증 API는 전역 Bearer 요구를 따른다")
    void apiDocs_publicAndProtectedOperations() throws Exception {
        // when, then
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security", empty()))
                .andExpect(jsonPath("$.paths['/api/v1/boards/{boardId}/posts'].get.security", empty()))
                .andExpect(jsonPath("$.paths['/api/v1/users/me'].get", not(hasKey("security"))));
    }


    @Test
    @DisplayName("Swagger UI 페이지는 인증 없이 열린다")
    void swaggerUi_public() throws Exception {
        // when, then
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("삭제된 내 글·내 댓글 엔드포인트는 API 문서에 없다")
    void apiDocs_noMyPostsOrMyComments() throws Exception {
        // when, then
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths", not(hasKey("/api/v1/users/me/posts"))))
                .andExpect(jsonPath("$.paths", not(hasKey("/api/v1/users/me/comments"))));
    }
}
