package com.devterse.terselog.api.common.web;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RequestBodySizeLimitFilterTest {

    private static final int MAX_BYTES = 100;

    @RestController
    static class EchoController {
        @PostMapping("/echo")
        public Map<String, Object> echo(@RequestBody Map<String, Object> body) {
            return body;
        }
    }

    private final RequestBodySizeLimitFilter filter = new RequestBodySizeLimitFilter(MAX_BYTES);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new EchoController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(filter)
                .build();
    }

    @Test
    @DisplayName("상한 이하의 JSON 본문은 그대로 처리한다")
    void smallBody_passes() throws Exception {
        mockMvc.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content("{\"a\":\"b\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.a").value("b"));
    }

    @Test
    @DisplayName("상한을 넘는 JSON 본문은 413(1006)으로 응답한다")
    void largeBody_returns413() throws Exception {
        String body = "{\"a\":\"" + "x".repeat(MAX_BYTES) + "\"}";

        mockMvc.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("1006"));
    }

    @Test
    @DisplayName("Content-Length가 상한을 넘으면 본문을 읽기 전에 거부한다")
    void declaredLengthOverLimit_rejectsBeforeReading() {
        MockHttpServletRequest declared = new MockHttpServletRequest("POST", "/echo") {
            @Override
            public long getContentLengthLong() {
                return MAX_BYTES + 1;
            }
        };
        declared.setContent("{}".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> filter.doFilter(declared, new MockHttpServletResponse(),
                (req, res) -> req.getInputStream().read()))
                .isInstanceOf(RequestBodyTooLargeException.class);
    }

    @Test
    @DisplayName("길이를 모르는 요청(chunked)도 읽은 양이 상한을 넘으면 거부한다")
    void unknownLengthOverLimit_rejectsWhileReading() {
        MockHttpServletRequest chunked = unknownLength(new byte[MAX_BYTES + 1]);

        assertThatThrownBy(() -> filter.doFilter(chunked, new MockHttpServletResponse(),
                (req, res) -> StreamUtils.copyToByteArray(req.getInputStream())))
                .isInstanceOf(RequestBodyTooLargeException.class);
    }

    @Test
    @DisplayName("길이를 모르는 요청이라도 상한까지는 읽을 수 있다(getReader 포함)")
    void unknownLengthWithinLimit_readsAll() throws Exception {
        MockHttpServletRequest chunked = unknownLength("가".repeat(MAX_BYTES / 3).getBytes(StandardCharsets.UTF_8));
        chunked.setCharacterEncoding("UTF-8");
        AtomicReference<String> read = new AtomicReference<>();

        filter.doFilter(chunked, new MockHttpServletResponse(),
                (req, res) -> read.set(StreamUtils.copyToString(req.getInputStream(), StandardCharsets.UTF_8)));
        MockHttpServletRequest again = unknownLength("가".repeat(MAX_BYTES / 3).getBytes(StandardCharsets.UTF_8));
        again.setCharacterEncoding("UTF-8");
        AtomicReference<String> readByReader = new AtomicReference<>();
        filter.doFilter(again, new MockHttpServletResponse(),
                (req, res) -> readByReader.set(req.getReader().readLine()));

        assertThat(read.get()).isEqualTo("가".repeat(MAX_BYTES / 3));
        assertThat(readByReader.get()).isEqualTo("가".repeat(MAX_BYTES / 3));
    }

    @Test
    @DisplayName("getReader로 읽어도 상한을 넘으면 거부한다")
    void readerOverLimit_rejects() {
        MockHttpServletRequest chunked = unknownLength(new byte[MAX_BYTES + 1]);

        assertThatThrownBy(() -> filter.doFilter(chunked, new MockHttpServletResponse(),
                (req, res) -> req.getReader().read(new char[MAX_BYTES * 2])))
                .isInstanceOf(RequestBodyTooLargeException.class);
    }

    @Test
    @DisplayName("multipart 요청은 감싸지 않는다(multipart 설정이 제한)")
    void multipart_isNotWrapped() throws Exception {
        MockHttpServletRequest multipart = new MockHttpServletRequest("POST", "/images");
        multipart.setContentType("Multipart/Form-Data; boundary=x");
        multipart.setContent(new byte[MAX_BYTES + 1]);
        AtomicReference<Object> passed = new AtomicReference<>();
        FilterChain chain = (req, res) -> passed.set(req);

        filter.doFilter(multipart, new MockHttpServletResponse(), chain);

        assertThat(passed.get()).isSameAs(multipart);
    }

    @Test
    @DisplayName("상한이 0 이하이면 만들 수 없다")
    void nonPositiveLimit_rejected() {
        assertThatThrownBy(() -> new RequestBodySizeLimitFilter(0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest unknownLength(byte[] content) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/echo") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }

            @Override
            public int getContentLength() {
                return -1;
            }
        };
        request.setContent(content);
        return request;
    }
}
