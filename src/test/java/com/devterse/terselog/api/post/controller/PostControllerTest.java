package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.post.service.PostService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.request.PostSearchAll;
import com.devterse.terselog.support.PostResponses;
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
        mockMvc = MockMvcBuilders.standaloneSetup(new PostController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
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
    @DisplayName("게시글 조회는 countView를 생략하면 조회수를 올리는 조회를 부른다")
    void get_countsViewByDefault() throws Exception {
        mockMvc.perform(get("/api/v1/posts/7")).andExpect(status().isOk());

        verify(service).get(eq(7L), any());
        verify(service, never()).getWithoutView(any());
    }

    @Test
    @DisplayName("게시글 조회에 countView=false를 주면 조회수를 올리지 않는 조회를 부른다")
    void get_countViewFalse() throws Exception {
        mockMvc.perform(get("/api/v1/posts/7").param("countView", "false")).andExpect(status().isOk());

        verify(service).getWithoutView(7L);
        verify(service, never()).get(any(), any());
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
    @DisplayName("게시글 등록 시 필수값이 비어 있으면 400과 1001 코드를 반환한다")
    void create_invalid_body() throws Exception {
        mockMvc.perform(post("/api/v1/boards/1/posts").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("1001"));
    }

    @Test
    @DisplayName("목록 검색어 101자 초과는 400과 1001 코드를 반환한다")
    void getList_keywordTooLong_body() throws Exception {
        mockMvc.perform(get("/api/v1/boards/1/posts").param("keyValue", "a".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("1001"));
    }

    @Test
    @DisplayName("앞뒤 공백 포함 105자라도 trim 뒤 100자면 400이 아니고 서비스에는 지운 값이 전달된다")
    void getList_keywordTrimmedWithinLimit() throws Exception {
        given(service.getList(eq(1L), any(PostSearch.class), any(Pageable.class))).willReturn(new PageImpl<>(new java.util.ArrayList<>(), org.springframework.data.domain.PageRequest.of(0, 10), 0));
        String padded = "  " + "a".repeat(100) + "   ";

        mockMvc.perform(get("/api/v1/boards/1/posts").param("keyValue", padded))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        org.mockito.ArgumentCaptor<PostSearch> captor = org.mockito.ArgumentCaptor.forClass(PostSearch.class);
        verify(service).getList(eq(1L), captor.capture(), any(Pageable.class));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().getKeyValue()).isEqualTo("a".repeat(100));
    }

    @Test
    @DisplayName("모든 게시판 목록은 앞뒤 공백을 지운 검색어와 페이지를 서비스에 넘긴다")
    void getAll_passesTrimmedKeyword() throws Exception {
        given(service.getAll(any(PostSearchAll.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(new java.util.ArrayList<>(), org.springframework.data.domain.PageRequest.of(1, 5), 12));

        mockMvc.perform(get("/api/v1/posts").param("keyValue", "  스프링 ").param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("p000"))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(12));

        org.mockito.ArgumentCaptor<PostSearchAll> search = org.mockito.ArgumentCaptor.forClass(PostSearchAll.class);
        verify(service).getAll(search.capture(), eq(org.springframework.data.domain.PageRequest.of(1, 5)));
        org.assertj.core.api.Assertions.assertThat(search.getValue().getKeyValue()).isEqualTo("스프링");
    }

    @Test
    @DisplayName("모든 게시판 목록도 검색어 101자 초과는 400과 1001이고 서비스를 호출하지 않는다")
    void getAll_keywordTooLong() throws Exception {
        mockMvc.perform(get("/api/v1/posts").param("keyValue", "a".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));
        verify(service, never()).getAll(any(PostSearchAll.class), any(Pageable.class));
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

    @Test
    @DisplayName("지원하지 않는 정렬 기준 LIKES는 400이고 서비스를 호출하지 않는다")
    void getList_likesSort_badRequest() throws Exception {
        mockMvc.perform(get("/api/v1/boards/1/posts").param("sortType", "LIKES"))
                .andExpect(status().isBadRequest());
        verify(service, never()).getList(eq(1L), any(PostSearch.class), any(Pageable.class));
    }

    @Test
    @DisplayName("조회순(HITS)과 댓글순(COMMENT)은 유효한 정렬 기준이다")
    void getList_validSorts_ok() throws Exception {
        given(service.getList(eq(1L), any(PostSearch.class), any(Pageable.class))).willReturn(new PageImpl<>(new java.util.ArrayList<>(), org.springframework.data.domain.PageRequest.of(0, 10), 0));
        for (String sort : new String[]{"HITS", "COMMENT"}) {
            mockMvc.perform(get("/api/v1/boards/1/posts").param("sortType", sort))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("게시글 조회는 요청의 remoteAddr을 서비스에 넘기고 응답에 viewCnt·commentCnt가 있으며 likeCnt·liked는 없다")
    void get_passesRemoteAddr_andHasViewCnt() throws Exception {
        com.devterse.terselog.api.user.entity.User author = com.devterse.terselog.api.user.entity.User.builder().email("a@a.com").nickname("nn").password("pw")
                .roles(java.util.Set.of(com.devterse.terselog.api.user.constants.Role.USER)).build();
        com.devterse.terselog.api.board.entity.Board board = com.devterse.terselog.api.board.entity.Board.builder().name("b").description("d").build();
        com.devterse.terselog.api.post.entity.Post entity = com.devterse.terselog.api.post.entity.Post.builder().title("t").content("c").board(board).user(author).build();
        given(service.get(eq(5L), eq("9.9.9.9"))).willReturn(PostResponses.detail(entity).withViewCnt(4));

        mockMvc.perform(get("/api/v1/posts/5").with(r -> { r.setRemoteAddr("9.9.9.9"); return r; }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("t"))
                .andExpect(jsonPath("$.data.viewCnt").value(4))
                .andExpect(jsonPath("$.data.commentCnt").value(0))
                .andExpect(jsonPath("$.data.likeCnt").doesNotExist())
                .andExpect(jsonPath("$.data.liked").doesNotExist());
    }
}
