package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.post.dto.request.PostDraftSave;
import com.devterse.terselog.api.post.service.PostDraftService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PostDraftControllerTest {

    @Mock PostDraftService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new PostDraftController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("쓰는 중인 글이라 제목이 비고 게시판이 없어도 201과 새 id를 준다")
    void create_allowsBlank() throws Exception {
        given(service.save(any(PostDraftSave.class))).willReturn(7L);

        mockMvc.perform(post("/api/v1/drafts").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\",\"content\":\"쓰는 중\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("p015"))
                .andExpect(jsonPath("$.data").value(7));
        verify(service).save(argThat(r -> r.getTitle().isEmpty() && r.getContent().equals("쓰는 중") && r.getBoardId() == null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":\"t\"}", "{\"content\":\"c\"}", "{}"})
    @DisplayName("수정에서 제목이나 본문 필드가 빠지면 지우지 않고 400이다")
    void update_missingField(String body) throws Exception {
        mockMvc.perform(put("/api/v1/drafts/7").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("본문은 게시글과 같이 10,000자까지 받는다")
    void update_contentLength() throws Exception {
        mockMvc.perform(put("/api/v1/drafts/7").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"t\",\"content\":\"" + "가".repeat(10000) + "\"}")).andExpect(status().isOk());
        verify(service).edit(eq(7L), any(PostDraftSave.class));

        mockMvc.perform(put("/api/v1/drafts/7").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"t\",\"content\":\"" + "가".repeat(10001) + "\"}")).andExpect(status().isBadRequest());
    }
}
