package com.devterse.terselog.api.comment.controller;

import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CommentControllerTest {

    static final String URL = "/api/v1/posts/100/comments";

    @Mock CommentService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new CommentController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("댓글 등록 성공 시 HTTP 201, c001 코드, data=새 댓글 id를 반환한다")
    void create_returns201() throws Exception {
        given(service.addComment(eq(100L), any())).willReturn(55L);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"댓글\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("c001"))
                .andExpect(jsonPath("$.data").value(55));
    }

    @Test
    @DisplayName("공백만 있는 content는 400과 content ValidationError이고 서비스는 호출되지 않는다")
    void create_blankContent() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.data[0].field").value("content"));

        verify(service, never()).addComment(any(), any());
    }

    @Test
    @DisplayName("길이를 넘는 content는 400과 content ValidationError이다")
    void create_tooLongContent() throws Exception {
        String content = "가".repeat(com.devterse.terselog.api.comment.entity.Comment.CONTENT_MAX_LENGTH + 1);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"" + content + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data[0].field").value("content"));

        verify(service, never()).addComment(any(), any());
    }

    @Test
    @DisplayName("댓글 수정 요청에 content가 없으면 400이고 서비스는 호출되지 않는다")
    void update_missingContent() throws Exception {
        mockMvc.perform(put(URL + "/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data[0].field").value("content"));

        verify(service, never()).edit(any(), any(), any());
    }

    @Test
    @DisplayName("page가 숫자가 아니면 400이고 서비스는 호출되지 않는다")
    void list_invalidPage() throws Exception {
        mockMvc.perform(get(URL).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(service, never()).getParentComments(any(), any());
    }

    @Test
    @DisplayName("댓글 목록은 200과 PageResponse 형태(page는 1부터)로 응답한다")
    void list_returnsPageResponse() throws Exception {
        // given
        Pageable pageable = PageRequest.of(0, 10);
        CommentResponse item = new CommentResponse(1L, 100L, null, "내용", false, 3L, "nick", false,
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 1, 0, 0));
        given(service.getParentComments(100L, pageable)).willReturn(new PageImpl<>(List.of(item), pageable, 1));

        // when & then
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value("c000"))
                .andExpect(jsonPath("$.data.content[0].id").value(1))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.first").value(true))
                .andExpect(jsonPath("$.data.last").value(true));
    }
}
