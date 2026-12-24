package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 내장 서버(앱 포트 + 관리 포트)로 Actuator 공개 범위를 확인한다. 실제 HTTP 호출이라 보안 필터 체인·포트 분리가 모두 적용된다.
 * 관리 포트는 임의 포트로 덮어 고정 8081 충돌을 피한다. 테스트 전용 MariaDB·Redis가 필요하다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
class ActuatorManagementPortDbTest {

    @LocalServerPort int appPort;
    @LocalManagementPort int managementPort;
    @Autowired Environment env;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    private HttpResponse<String> call(String method, int port, String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody()).build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("관리 포트는 앱 포트와 다르다")
    void portsDiffer() {
        assertThat(managementPort).isNotEqualTo(appPort);
    }

    @Test
    @DisplayName("관리 포트에서 health는 200이고 db·redis 구성 요소가 있고 mail은 없다")
    void health() throws Exception {
        HttpResponse<String> r = call("GET", managementPort, "/actuator/health");

        assertThat(r.statusCode()).isEqualTo(200);
        JsonNode components = mapper.readTree(r.body()).path("components");
        assertThat(components.has("db")).isTrue();
        assertThat(components.has("redis")).isTrue();
        assertThat(components.has("mail")).isFalse();
    }

    @Test
    @DisplayName("관리 포트에서 info와 metrics 미터 조회는 200이다")
    void infoAndMetrics() throws Exception {
        assertThat(call("GET", managementPort, "/actuator/info").statusCode()).isEqualTo(200);
        assertThat(call("GET", managementPort, "/actuator/metrics/hikaricp.connections.active").statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("관리 포트에서도 POST health, 미공개 엔드포인트(env), 링크 목록은 401이다")
    void notExposed() throws Exception {
        assertThat(call("POST", managementPort, "/actuator/health").statusCode()).isEqualTo(401);
        assertThat(call("GET", managementPort, "/actuator/env").statusCode()).isEqualTo(401);
        assertThat(call("GET", managementPort, "/actuator").statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("앱 포트에서 /actuator/health는 401이다")
    void appPortClosed() throws Exception {
        assertThat(call("GET", appPort, "/actuator/health").statusCode()).isEqualTo(401);
    }
}
