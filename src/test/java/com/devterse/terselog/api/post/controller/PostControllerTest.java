package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.post.service.PostService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PostControllerTest {

    @Mock PostService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new PostController(service)).build();
    }

    @Test
    @DisplayName("게시글 등록 성공 시 HTTP 201과 p001 코드를 반환한다")
    void create_returns201() throws Exception {
        org.mockito.BDDMockito.given(service.save(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.any())).willReturn(77L);
        mockMvc.perform(post("/api/v1/boards/1/posts").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"t\",\"content\":\"c\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("p001"))
                .andExpect(jsonPath("$.data").value(77));
    }

    @Test
    @DisplayName("게시글 등록 시 필수값이 비어 있으면 201이 아니다")
    void create_invalid() throws Exception {
        mockMvc.perform(post("/api/v1/boards/1/posts").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("목록 검색어 101자는 400이고 서비스를 호출하지 않는다")
    void getList_keywordTooLong() throws Exception {
        mockMvc.perform(get("/api/v1/boards/1/posts").param("keyValue", "a".repeat(101)))
                .andExpect(status().isBadRequest());
        verify(service, never()).getList(eq(1L), any(PostSearch.class), any(Pageable.class));
    }

    @Test
    @DisplayName("목록 검색어 100자는 200이고 p000 코드를 반환한다")
    void getList_keyword100() throws Exception {
        given(service.getList(eq(1L), any(PostSearch.class), any(Pageable.class))).willReturn(new PageImpl<>(new java.util.ArrayList<>(), org.springframework.data.domain.PageRequest.of(0, 10), 0));
        mockMvc.perform(get("/api/v1/boards/1/posts").param("keyValue", "a".repeat(100)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));
    }

    @Test
    @DisplayName("목록 응답은 PageResponse 형태(content, 1부터 시작하는 page 등)로 ResponseDto.data에 담긴다")
    void getList_pageResponseShape() throws Exception {
        given(service.getList(eq(1L), any(PostSearch.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(new java.util.ArrayList<>(), org.springframework.data.domain.PageRequest.of(1, 10), 25));

        mockMvc.perform(get("/api/v1/boards/1/posts").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("p000"))
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.totalElements").value(25))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andExpect(jsonPath("$.data.first").value(false))
                .andExpect(jsonPath("$.data.last").value(false))
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.number").doesNotExist())
                .andExpect(jsonPath("$.data.pageable").doesNotExist());
    }
}
