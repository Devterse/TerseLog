package com.devterse.terselog.api.user.controller;

import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.post.service.PostService;
import com.devterse.terselog.api.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock UserService service;
    @Mock PostService postService;
    @Mock CommentService commentService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new UserController(service, postService, commentService)).build();
    }

    @Test
    @DisplayName("회원 등록 성공 시 HTTP 201과 u001 코드를 반환한다")
    void create_returns201() throws Exception {
        org.mockito.BDDMockito.given(service.join(org.mockito.ArgumentMatchers.any())).willReturn(77L);
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"user1\",\"email\":\"e@e.com\",\"nickname\":\"닉네임\",\"password\":\"password1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("u001"))
                .andExpect(jsonPath("$.data").value(77));
    }

    @Test
    @DisplayName("회원 등록 시 필수값이 비어 있으면 201이 아니다")
    void create_invalid() throws Exception {
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
    }
}
