package com.devterse.terselog.api.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * API 문서(springdoc-openapi). Swagger UI: {@code /swagger-ui.html}, OpenAPI JSON: {@code /v3/api-docs}.
 * 모든 API에 Bearer JWT를 기본으로 걸고, 공개 API는 컨트롤러에서 {@code @SecurityRequirements}로 뺀다.
 * prod 프로필에서는 기본으로 꺼져 있다(application-prod.properties의 SPRINGDOC_ENABLED).
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";

    /** SecurityConfig에서 인증 없이 허용하는 문서 경로. 문서가 꺼져 있으면 404다. */
    public static final String[] DOC_PATHS = {"/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**"};

    private static final String DESCRIPTION = """
            TerseLog 블로그 백엔드 API.

            **인증 방법**
            1. `POST /api/v1/auth/login`으로 로그인해 응답의 `accessToken`을 복사한다.
            2. 오른쪽 위 **Authorize**에 토큰만 붙여 넣는다(`Bearer ` 접두사는 자동으로 붙는다).
            3. 자물쇠 표시가 있는 API는 토큰이 필요하다. 표시가 없으면 공개 API다.

            Refresh Token은 HttpOnly 쿠키로 발급되고, 브라우저가 `/refresh`·`/logout` 요청에 자동으로 보낸다.
            실시간 채팅 메시지(STOMP `/ws-chat`, `/pub/chat/message`)는 이 문서에 포함되지 않는다.
            """;

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("TerseLog API")
                        .version("v1")
                        .description(DESCRIPTION))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("로그인 응답의 accessToken")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
