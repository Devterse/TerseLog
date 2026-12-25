package com.devterse.terselog.api.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 깨진 쿼리 문자열은 Tomcat이 파라미터를 읽을 때 거부한다. MockMvc는 Tomcat을 거치지 않으므로 실제 내장 서버로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class MalformedQueryDbTest {

    @LocalServerPort int port;

    @ParameterizedTest
    @ValueSource(strings = {"%zz", "%FF%FE", "%"})
    @DisplayName("쿼리 문자열의 퍼센트 인코딩이 깨졌으면 500이 아니라 400 1000이고, 오류 로그와 입력값을 남기지 않는다")
    void malformedQuery_400(String broken, CapturedOutput output) throws Exception {
        // given: URI는 깨진 인코딩을 거부하므로 검사하지 않는 URL 생성자로 만든다
        URL url = new URL(URI.create("http://localhost:" + port).toURL(), "/api/v1/boards/1/posts?keyValue=secret" + broken);

        // when
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        int status = connection.getResponseCode();
        String body = new String(connection.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        // then
        assertThat(status).isEqualTo(400);
        assertThat(body).contains("\"code\":\"1000\"", "\"status\":400");
        assertThat(output).doesNotContain("처리되지 않은 예외").doesNotContain("keyValue=secret").doesNotContain("[secret");
    }
}
