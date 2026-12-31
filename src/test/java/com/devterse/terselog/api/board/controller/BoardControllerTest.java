package com.devterse.terselog.api.board.controller;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.dto.request.BoardCreate;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.board.service.BoardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BoardControllerTest {

    @Mock BoardService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new BoardController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("게시판 등록 성공 시 HTTP 201과 b001 코드를 반환한다")
    void create_returns201() throws Exception {
        org.mockito.BDDMockito.given(service.save(org.mockito.ArgumentMatchers.any())).willReturn(77L);
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"n\",\"description\":\"d\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("b001"))
                .andExpect(jsonPath("$.data").value(77));
    }

    @Test
    @DisplayName("게시판 등록 시 필수값이 비어 있으면 201이 아니다")
    void create_invalid() throws Exception {
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("게시판 등록 요청의 이름·설명은 앞뒤 공백을 지운 값으로 서비스에 전달된다")
    void create_stripsWhitespace() throws Exception {
        // given
        ArgumentCaptor<BoardCreate> captor = ArgumentCaptor.forClass(BoardCreate.class);

        // when
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  공지 \",\"description\":\" 알림 \"}"))
                .andExpect(status().isCreated());

        // then
        verify(service).save(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("공지");
        assertThat(captor.getValue().getDescription()).isEqualTo("알림");
    }

    @Test
    @DisplayName("게시판 수정 요청의 이름·설명도 앞뒤 공백을 지운 값으로 서비스에 전달된다")
    void update_stripsWhitespace() throws Exception {
        // given
        ArgumentCaptor<BoardEdit> captor = ArgumentCaptor.forClass(BoardEdit.class);

        // when
        mockMvc.perform(put("/api/v1/boards/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" 자유 \",\"description\":\"  설명\",\"writePermission\":\"USER\"}"))
                .andExpect(status().isOk());

        // then
        verify(service).edit(eq(3L), captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("자유");
        assertThat(captor.getValue().getDescription()).isEqualTo("설명");
    }

    @Test
    @DisplayName("공백만 있는 이름은 지운 뒤 빈 값이 되어 검증에서 400으로 막히고 서비스는 호출되지 않는다")
    void create_blankAfterStrip_badRequest() throws Exception {
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \",\"description\":\"d\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).save(any());
    }

    @Test
    @DisplayName("게시판 등록 시 글쓰기 권한을 고르면 그대로 전달되고, 생략하면 엔티티는 USER가 된다")
    void create_writePermission() throws Exception {
        // given
        ArgumentCaptor<BoardCreate> captor = ArgumentCaptor.forClass(BoardCreate.class);

        // when
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"공지\",\"description\":\"d\",\"writePermission\":\"ADMIN\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"자유\",\"description\":\"d\"}"))
                .andExpect(status().isCreated());

        // then
        verify(service, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).toEntity().getWritePermission()).isEqualTo(BoardWritePermission.ADMIN);
        assertThat(captor.getAllValues().get(1).getWritePermission()).isNull();
        assertThat(captor.getAllValues().get(1).toEntity().getWritePermission()).isEqualTo(BoardWritePermission.USER);
    }

    @Test
    @DisplayName("게시판 수정에서 글쓰기 권한을 빠뜨리면 400이고 서비스는 호출되지 않는다(기본값으로 몰래 바뀌지 않게)")
    void update_missingWritePermission_badRequest() throws Exception {
        mockMvc.perform(put("/api/v1/boards/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"자유\",\"description\":\"설명\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).edit(any(), any());
    }

    @Test
    @DisplayName("없는 글쓰기 권한 값은 400이다")
    void create_unknownWritePermission_badRequest() throws Exception {
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"n\",\"description\":\"d\",\"writePermission\":\"OWNER\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).save(any());
    }

    @Test
    @DisplayName("게시판 등록 시 아이콘을 고르면 그대로 전달되고, 생략하면 엔티티는 FOLDER가 된다")
    void create_icon() throws Exception {
        // given
        ArgumentCaptor<BoardCreate> captor = ArgumentCaptor.forClass(BoardCreate.class);

        // when
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"여행\",\"description\":\"d\",\"icon\":\"PLANE\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"자유\",\"description\":\"d\"}"))
                .andExpect(status().isCreated());

        // then
        verify(service, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).toEntity().getIcon()).isEqualTo(BoardIcon.PLANE);
        assertThat(captor.getAllValues().get(1).toEntity().getIcon()).isEqualTo(BoardIcon.FOLDER);
    }

    @Test
    @DisplayName("없는 아이콘 값은 400이다")
    void create_unknownIcon_badRequest() throws Exception {
        mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"n\",\"description\":\"d\",\"icon\":\"<svg>\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).save(any());
    }
}
