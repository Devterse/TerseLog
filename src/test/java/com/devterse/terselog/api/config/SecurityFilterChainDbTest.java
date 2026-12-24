package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.jwt.JwtProperties;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.support.JwtTestSupport;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 실제 보안 필터 체인(JWT 필터 + SecurityConfig matcher + 401/403 핸들러)을 통과하는 통합 테스트.
 * 전체 컨텍스트를 띄우므로 테스트 전용 MariaDB·Redis가 필요하다. 테스트 트랜잭션 안에서 회원을 만들고 롤백한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityFilterChainDbTest {

    @Autowired MockMvc mockMvc;
    @Autowired org.springframework.context.ApplicationContext applicationContext;
    @Autowired UserRepository userRepository;
    @Autowired JwtUtil jwtUtil;
    @Autowired JwtProperties jwtProperties;
    @Autowired BoardRepository boardRepository;

    String userToken;
    String adminToken;
    User member;

    @BeforeEach
    void setUp() {
        member = saveUser(Role.USER);
        userToken = bearer(member);
        adminToken = bearer(saveUser(Role.ADMIN));
    }

    private User saveUser(Role role) {
        String s = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.saveAndFlush(User.builder().username("s" + s).email(s + "@t.com").nickname("n" + s)
                .password("enc").roles(Set.of(role)).build());
    }

    private String bearer(User u) {
        return "Bearer " + jwtUtil.createAccessToken(u.getId(), u.getUsername(), Set.of(Role.valueOf(u.getRoles().iterator().next().name()).name()), u.getTokenVersion());
    }

    private void assertUnauthorized(ResultActions r) throws Exception {
        r.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("a009"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("토큰 없이 보호된 API를 호출하면 401과 a009 JSON 본문을 돌려준다")
    void noToken_401() throws Exception {
        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me")));
    }

    @Test
    @DisplayName("만료된 Access Token으로 보호 API를 호출하면 401 a009다(클라이언트는 이 코드로 /auth/refresh를 호출한다)")
    void expiredToken_401() throws Exception {
        String expired = "Bearer " + io.jsonwebtoken.Jwts.builder().subject(member.getUsername())
                .claim("userId", member.getId()).claim("roles", java.util.List.of("USER"))
                .claim("tokenVersion", member.getTokenVersion())
                .expiration(new java.util.Date(System.currentTimeMillis() - 60_000L))
                .signWith(jwtProperties.getSecretKey()).compact();

        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me").header("Authorization", expired)));
    }

    @Test
    @DisplayName("JwtAuthenticationFilter는 빈이 아니다(SecurityConfig가 new로 체인에만 넣는다. 빈이면 서블릿 필터로 자동 등록돼 이중 실행된다)")
    void jwtFilterIsNotBean() {
        assertThat(applicationContext.getBeanNamesForType(com.devterse.terselog.api.auth.jwt.JwtAuthenticationFilter.class)).isEmpty();
    }

    @Test
    @DisplayName("깨진 토큰·Bearer가 아닌 헤더는 401 a009다")
    void invalidToken_401() throws Exception {
        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer not.a.jwt")));
    }

    @Test
    @DisplayName("tokenVersion이 현재 값과 다른 토큰은 401 a009다(비밀번호 변경 후 구 토큰)")
    void staleTokenVersion_401() throws Exception {
        String stale = "Bearer " + jwtUtil.createAccessToken(member.getId(), member.getUsername(), Set.of("USER"), member.getTokenVersion() + 1);

        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me").header("Authorization", stale)));
    }

    @Test
    @DisplayName("exp 없는 토큰은 서명·userId·tokenVersion이 맞아도 401 a009다")
    void tokenWithoutExp_401() throws Exception {
        String noExp = "Bearer " + JwtTestSupport.tokenWithoutExp(member.getId(), member.getUsername(),
                member.getTokenVersion(), jwtProperties.getSecretKey());

        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me").header("Authorization", noExp)));
    }

    @Test
    @DisplayName("모든 기기 로그아웃은 /api/v1/auth 아래지만 토큰이 없으면 401이다")
    void logoutAll_noToken_401() throws Exception {
        assertUnauthorized(mockMvc.perform(post("/api/v1/auth/logout-all")));
    }

    @Test
    @DisplayName("유효한 토큰이면 본인 조회가 200이다")
    void validToken_200() throws Exception {
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", userToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("일반 회원이 회원 목록(GET /api/v1/users)을 호출하면 403과 a013이다")
    void userList_forbiddenForUser() throws Exception {
        mockMvc.perform(get("/api/v1/users").header("Authorization", userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("a013"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("ADMIN은 회원 목록을 조회할 수 있고 응답은 PageResponse 형태(page 1부터)다")
    void userList_okForAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/users").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.pageable").doesNotExist());
    }

    @Test
    @DisplayName("토큰 없이 회원 목록을 호출하면 403이 아니라 401이다")
    void userList_noToken_401() throws Exception {
        assertUnauthorized(mockMvc.perform(get("/api/v1/users")));
    }

    @Test
    @DisplayName("게시판·게시글 GET은 토큰 없이도 인증에 막히지 않는다")
    void publicGets_notBlocked() throws Exception {
        mockMvc.perform(get("/api/v1/boards")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/boards/999999999/posts"))
                .andExpect(status().is(org.hamcrest.Matchers.not(401)))
                .andExpect(status().is(org.hamcrest.Matchers.not(403)));
    }

    @Test
    @DisplayName("같은 경로라도 게시글 쓰기(POST)·삭제(DELETE)는 토큰이 없으면 401이다")
    void postWrites_requireAuth() throws Exception {
        assertUnauthorized(mockMvc.perform(post("/api/v1/boards/1/posts")
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"t\",\"content\":\"c\"}")));
        assertUnauthorized(mockMvc.perform(delete("/api/v1/posts/1")));
    }

    private Board saveBoard(BoardWritePermission permission) {
        return boardRepository.saveAndFlush(Board.builder().name("b" + UUID.randomUUID().toString().substring(0, 8))
                .description("d").writePermission(permission).build());
    }

    private static final String POST_BODY = "{\"title\":\"t\",\"content\":\"c\"}";

    @Test
    @DisplayName("일반 회원은 USER 게시판에 글을 등록할 수 있다(201, 게시판 ADMIN matcher보다 앞선 authenticated 규칙)")
    void boardPost_user_createsInUserBoard_201() throws Exception {
        Board board = saveBoard(BoardWritePermission.USER);

        mockMvc.perform(post("/api/v1/boards/" + board.getId() + "/posts").header("Authorization", userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(POST_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201));
    }

    @Test
    @DisplayName("일반 회원이 ADMIN 전용 게시판에 글을 등록하면 403 p012다")
    void boardPost_user_adminBoard_403() throws Exception {
        Board board = saveBoard(BoardWritePermission.ADMIN);

        mockMvc.perform(post("/api/v1/boards/" + board.getId() + "/posts").header("Authorization", userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(POST_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("p012"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("일반 회원은 게시판 수정·삭제도 403 a013이다")
    void boardWrites_user_403() throws Exception {
        Board board = saveBoard(BoardWritePermission.USER);
        String body = "{\"name\":\"x\",\"description\":\"d\",\"writePermission\":\"USER\"}";

        mockMvc.perform(put("/api/v1/boards/" + board.getId()).header("Authorization", userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("a013"));
        mockMvc.perform(delete("/api/v1/boards/" + board.getId()).header("Authorization", userToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("a013"));
    }

    @Test
    @DisplayName("비로그인이 게시판별 글 목록을 조회하면 200, 없는 게시판은 404 b003이다")
    void boardPosts_publicList() throws Exception {
        Board board = saveBoard(BoardWritePermission.USER);

        mockMvc.perform(get("/api/v1/boards/" + board.getId() + "/posts")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/boards/999999999/posts"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("b003"));
    }

    @Test
    @DisplayName("옛 URL(GET /api/v1/posts/board/1)은 404다")
    void oldBoardPostsUrl_404() throws Exception {
        mockMvc.perform(get("/api/v1/posts/board/1")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("게시판 등록은 ADMIN만 가능하다: 무토큰 401, 일반 회원 403")
    void boardCreate_adminOnly() throws Exception {
        String body = "{\"name\":\"보안테스트\",\"description\":\"d\"}";
        assertUnauthorized(mockMvc.perform(post("/api/v1/boards").contentType(MediaType.APPLICATION_JSON).content(body)));
        mockMvc.perform(post("/api/v1/boards").header("Authorization", userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("a013"));
    }

    @Test
    @DisplayName("회원가입(POST /api/v1/users)은 토큰 없이 인증을 통과해 검증 단계(400)까지 간다")
    void join_isPublic() throws Exception {
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));
    }

    @Test
    @DisplayName("이미지 업로드는 로그인이 필요하고, 정의되지 않은 경로도 기본적으로 인증을 요구한다")
    void imageUpload_andUnknownPath_requireAuth() throws Exception {
        assertUnauthorized(mockMvc.perform(post("/api/v1/images")));
        assertUnauthorized(mockMvc.perform(get("/api/v1/does-not-exist")));
    }

    private ResultActions patchRole(String token, Long targetId, String body) throws Exception {
        var req = patch("/api/v1/users/" + targetId + "/role").contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            req = req.header("Authorization", token);
        }
        return mockMvc.perform(req);
    }

    @Test
    @DisplayName("권한 변경(PATCH /users/{id}/role)은 토큰 없이 401 a009다")
    void roleChange_noToken_401() throws Exception {
        assertUnauthorized(patchRole(null, member.getId(), "{\"role\":\"ADMIN\"}"));
    }

    @Test
    @DisplayName("권한 변경은 일반 회원이 호출하면 403 a013이고 대상은 바뀌지 않는다(자기 자신 포함)")
    void roleChange_user_403() throws Exception {
        User other = saveUser(Role.USER);

        patchRole(userToken, other.getId(), "{\"role\":\"ADMIN\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("a013"))
                .andExpect(jsonPath("$.status").value(403));
        patchRole(userToken, member.getId(), "{\"role\":\"ADMIN\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("a013"));
        org.assertj.core.api.Assertions.assertThat(userRepository.findById(other.getId()).orElseThrow().isAdmin()).isFalse();
        org.assertj.core.api.Assertions.assertThat(userRepository.findById(member.getId()).orElseThrow().isAdmin()).isFalse();
    }

    @Test
    @DisplayName("ADMIN이 일반 회원을 ADMIN으로 올리면 200 u014이고 역할이 바뀐다")
    void roleChange_admin_200() throws Exception {
        patchRole(adminToken, member.getId(), "{\"role\":\"ADMIN\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("u014"))
                .andExpect(jsonPath("$.status").value(200));

        org.assertj.core.api.Assertions.assertThat(userRepository.findById(member.getId()).orElseThrow().isAdmin()).isTrue();
    }

    @Test
    @DisplayName("ADMIN이 자기 자신의 권한을 바꾸면 403 u015다")
    void roleChange_self_403() throws Exception {
        User admin = saveUser(Role.ADMIN);

        patchRole(bearer(admin), admin.getId(), "{\"role\":\"USER\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("u015"));
    }

    @Test
    @DisplayName("없는 회원 id는 404 u003이다")
    void roleChange_notFound_404() throws Exception {
        patchRole(adminToken, 999_999_999L, "{\"role\":\"USER\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("u003"));
    }

    @Test
    @DisplayName("정의되지 않은 role 값은 400 1000, role 누락은 400 1001이다")
    void roleChange_badBody_400() throws Exception {
        patchRole(adminToken, member.getId(), "{\"role\":\"SUPERUSER\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"))
                .andExpect(jsonPath("$.status").value(400));
        patchRole(adminToken, member.getId(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"))
                .andExpect(jsonPath("$.status").value(400));
        patchRole(adminToken, member.getId(), "{\"role\":null}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));
    }

    @Test
    @DisplayName("관리자 권한을 회수당한 회원의 기존 Access Token은 /users/me에서 401 a009다(tokenVersion 불일치)")
    void revokedAdmin_oldAccessToken_401() throws Exception {
        User target = saveUser(Role.ADMIN);
        String oldToken = bearer(target);
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", oldToken)).andExpect(status().isOk());

        patchRole(adminToken, target.getId(), "{\"role\":\"USER\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("u014"));

        assertUnauthorized(mockMvc.perform(get("/api/v1/users/me").header("Authorization", oldToken)));
        // 새 버전으로 발급한 토큰은 통과하고 역할은 USER다
        User reloaded = userRepository.findById(target.getId()).orElseThrow();
        org.assertj.core.api.Assertions.assertThat(reloaded.getTokenVersion()).isEqualTo(1);
        mockMvc.perform(get("/api/v1/users").header("Authorization", bearer(reloaded)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("a013"));
    }

    // ---- 토큰 없이 호출하면 401인 경로(matcher를 넓히는 회귀 방지) ----

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> protectedRequests() {
        String json = MediaType.APPLICATION_JSON_VALUE;
        String image = "0b6f4a8e-3c1d-4f2a-9e7b-123456789abc.png";
        return java.util.stream.Stream.of(
                org.junit.jupiter.params.provider.Arguments.of("PUT 게시글 수정", put("/api/v1/posts/1").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("PUT 게시판 수정", put("/api/v1/boards/1").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("DELETE 게시판 삭제", delete("/api/v1/boards/1")),
                org.junit.jupiter.params.provider.Arguments.of("POST 댓글 등록", post("/api/v1/posts/1/comments").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("PUT 댓글 수정", put("/api/v1/posts/1/comments/1").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("DELETE 댓글 삭제", delete("/api/v1/posts/1/comments/1")),
                org.junit.jupiter.params.provider.Arguments.of("DELETE 이미지 삭제", delete("/api/v1/images/" + image)),
                org.junit.jupiter.params.provider.Arguments.of("PATCH 비밀번호 변경", patch("/api/v1/users/1/password").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("PATCH 계정 변경", patch("/api/v1/users/1/account").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("GET 회원 조회", get("/api/v1/users/1")),
                org.junit.jupiter.params.provider.Arguments.of("PUT 회원 수정", put("/api/v1/users/1").contentType(json).content("{}")),
                org.junit.jupiter.params.provider.Arguments.of("DELETE 회원 탈퇴", delete("/api/v1/users/1")));
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.MethodSource("protectedRequests")
    @DisplayName("토큰 없이 호출하면 401과 a009 JSON 본문을 돌려준다")
    void protectedEndpoint_noToken_401(String name, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        assertUnauthorized(mockMvc.perform(request));
    }
}
