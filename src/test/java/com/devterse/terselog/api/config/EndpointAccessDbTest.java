package com.devterse.terselog.api.config;

import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.user.constants.Role;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 모든 API의 공개 범위를 표 하나로 고정한다. 컨트롤러에 등록된 매핑을 앱에서 읽어 표와 비교하므로, API를 추가하고 표(와 SecurityConfig)를
 * 고치지 않으면 실패한다. 토큰 검증은 SecurityFilterChainDbTest가 확인하고, 여기서는 matcher만 보므로 로그인 회원을 토큰 없이 흉내 낸다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)   // @MethodSource가 주입받은 매핑을 쓴다
class EndpointAccessDbTest {

    /** PUBLIC: 누구나, LOGIN: 로그인 회원(본인 확인은 서비스), ADMIN: 관리자만 */
    enum Access { PUBLIC, LOGIN, ADMIN }

    private static final Map<String, Access> EXPECTED = Map.ofEntries(
            entry("POST /api/v1/auth/login", Access.PUBLIC),
            entry("POST /api/v1/auth/refresh", Access.PUBLIC),
            entry("POST /api/v1/auth/logout", Access.PUBLIC),
            entry("POST /api/v1/auth/logout-all", Access.LOGIN),
            entry("POST /api/v1/auth/password-reset", Access.PUBLIC),
            entry("POST /api/v1/auth/password-reset/confirm", Access.PUBLIC),
            entry("POST /api/v1/auth/email-verification", Access.PUBLIC),
            entry("POST /api/v1/auth/email-verification/confirm", Access.PUBLIC),
            entry("GET /api/v1/auth/oauth/providers", Access.PUBLIC),
            entry("POST /api/v1/auth/oauth/{provider}/start", Access.PUBLIC),
            entry("POST /api/v1/auth/oauth/{provider}/login", Access.PUBLIC),
            entry("POST /api/v1/auth/oauth/signup", Access.PUBLIC),
            entry("GET /api/v1/auth/oauth/accounts", Access.LOGIN),
            entry("POST /api/v1/auth/oauth/{provider}/withdraw/start", Access.LOGIN),
            entry("POST /api/v1/auth/oauth/{provider}/withdraw", Access.LOGIN),
            entry("POST /api/v1/users", Access.PUBLIC),
            entry("GET /api/v1/users", Access.ADMIN),
            entry("GET /api/v1/users/me", Access.LOGIN),
            entry("GET /api/v1/users/{id}", Access.LOGIN),
            entry("PUT /api/v1/users/{id}", Access.LOGIN),
            entry("DELETE /api/v1/users/{id}", Access.LOGIN),
            entry("PATCH /api/v1/users/{id}/password", Access.LOGIN),
            entry("PATCH /api/v1/users/{id}/account", Access.LOGIN),
            entry("PATCH /api/v1/users/{id}/role", Access.ADMIN),
            entry("GET /api/v1/boards", Access.PUBLIC),
            entry("GET /api/v1/boards/{boardId}", Access.PUBLIC),
            entry("POST /api/v1/boards", Access.ADMIN),
            entry("PUT /api/v1/boards/{boardId}", Access.ADMIN),
            entry("DELETE /api/v1/boards/{boardId}", Access.ADMIN),
            entry("GET /api/v1/boards/{boardId}/posts", Access.PUBLIC),
            entry("POST /api/v1/boards/{boardId}/posts", Access.LOGIN),
            entry("GET /api/v1/posts", Access.PUBLIC),
            entry("GET /api/v1/posts/{postId}", Access.PUBLIC),
            entry("GET /api/v1/posts/{postId}/adjacent", Access.PUBLIC),
            entry("PUT /api/v1/posts/{postId}", Access.LOGIN),
            entry("DELETE /api/v1/posts/{postId}", Access.LOGIN),
            entry("GET /api/v1/posts/{postId}/comments", Access.PUBLIC),
            entry("GET /api/v1/posts/{postId}/comments/{commentId}/replies", Access.PUBLIC),
            entry("POST /api/v1/posts/{postId}/comments", Access.LOGIN),
            entry("PUT /api/v1/posts/{postId}/comments/{commentId}", Access.LOGIN),
            entry("DELETE /api/v1/posts/{postId}/comments/{commentId}", Access.LOGIN),
            entry("GET /api/v1/drafts", Access.LOGIN),
            entry("POST /api/v1/drafts", Access.LOGIN),
            entry("GET /api/v1/drafts/{draftId}", Access.LOGIN),
            entry("PUT /api/v1/drafts/{draftId}", Access.LOGIN),
            entry("DELETE /api/v1/drafts/{draftId}", Access.LOGIN),
            entry("GET /api/v1/schedules", Access.LOGIN),
            entry("POST /api/v1/schedules", Access.LOGIN),
            entry("PUT /api/v1/schedules/{scheduleId}", Access.LOGIN),
            entry("DELETE /api/v1/schedules/{scheduleId}", Access.LOGIN),
            entry("GET /api/v1/notifications", Access.LOGIN),
            entry("GET /api/v1/notifications/unread-count", Access.LOGIN),
            entry("PATCH /api/v1/notifications/{notificationId}/read", Access.LOGIN),
            entry("PATCH /api/v1/notifications/read", Access.LOGIN),
            entry("GET /api/v1/notifications/settings", Access.LOGIN),
            entry("PUT /api/v1/notifications/settings", Access.LOGIN),
            entry("POST /api/v1/images", Access.LOGIN),
            entry("DELETE /api/v1/images/{filename}", Access.LOGIN));

    private static final String UNAUTHENTICATED = "a009";
    private static final String FORBIDDEN = "a013";
    // 경로 변수에 넣는 없는 id. 컨트롤러까지 가도 데이터를 바꾸지 않는다
    private static final String MISSING_ID = "999999999";

    @Autowired MockMvc mockMvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("앱에 등록된 모든 API가 공개 범위 표에 있고, 표에 없어진 API가 남아 있지 않다")
    void everyEndpointIsListed() {
        assertThat(registeredEndpoints()).containsExactlyInAnyOrderElementsOf(EXPECTED.keySet());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("registeredEndpoints")
    @DisplayName("로그인하지 않으면 공개 API만 보안 필터를 통과한다")
    void anonymous(String endpoint) throws Exception {
        String code = codeOf(call(endpoint));

        if (EXPECTED.get(endpoint) == Access.PUBLIC) {
            assertThat(code).isNotIn(UNAUTHENTICATED, FORBIDDEN);
        } else {
            assertThat(code).isEqualTo(UNAUTHENTICATED);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("adminEndpoints")
    @DisplayName("일반 회원이 관리자 API를 호출하면 403 a013이다")
    void member_cannotCallAdminEndpoints(String endpoint) throws Exception {
        mockMvc.perform(call(endpoint).with(user(loginUser(Role.USER))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(FORBIDDEN));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("adminEndpoints")
    @DisplayName("관리자는 관리자 API의 보안 필터를 통과한다")
    void admin_canCallAdminEndpoints(String endpoint) throws Exception {
        assertThat(codeOf(call(endpoint).with(user(loginUser(Role.ADMIN))))).isNotIn(UNAUTHENTICATED, FORBIDDEN);
    }

    Set<String> registeredEndpoints() {
        String appPackage = "com.devterse.terselog";
        return handlerMapping.getHandlerMethods().entrySet().stream()
                .filter(e -> e.getValue().getBeanType().getName().startsWith(appPackage))
                .flatMap(e -> e.getKey().getPatternValues().stream()
                        .flatMap(path -> methods(e.getKey().getMethodsCondition().getMethods()).map(m -> m + " " + path)))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    // 메서드를 정하지 않은 매핑(@RequestMapping만)은 모든 메서드를 받으므로 표에 없는 이름(ANY)으로 드러낸다
    private static Stream<String> methods(Set<RequestMethod> methods) {
        return methods.isEmpty() ? Stream.of("ANY") : methods.stream().map(Enum::name);
    }

    Stream<String> adminEndpoints() {
        return EXPECTED.entrySet().stream().filter(e -> e.getValue() == Access.ADMIN).map(Map.Entry::getKey).sorted();
    }

    private static MockHttpServletRequestBuilder call(String endpoint) {
        String[] parts = endpoint.split(" ");
        return request(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{\\w+}", MISSING_ID))
                .contentType(MediaType.APPLICATION_JSON).content("{}");
    }

    private String codeOf(MockHttpServletRequestBuilder request) throws Exception {
        String body = mockMvc.perform(request).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.code");
    }

    private static CustomUserDetails loginUser(Role role) {
        return CustomUserDetails.builder().userId(Long.valueOf(MISSING_ID)).email("access@t.com").password("pw")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))).build();
    }
}
