package com.devterse.terselog.api.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    @DisplayName("응답 헤더 X-Trace-Id는 32자 소문자 hex이고, 체인 안의 MDC와 같다")
    void headerAndMdc() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inChain = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest(), response, (req, res) -> inChain.set(MDC.get("traceId")));

        String header = response.getHeader("X-Trace-Id");
        assertThat(header).matches("[0-9a-f]{32}");
        assertThat(inChain.get()).isEqualTo(header);
    }

    @Test
    @DisplayName("요청이 끝나면 MDC에 traceId가 남지 않는다")
    void mdcClearedAfter() throws Exception {
        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), (req, res) -> { });

        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    @DisplayName("요청이 보낸 X-Trace-Id는 무시하고 새 값을 만든다")
    void ignoresIncomingHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Trace-Id", "evil\nvalue");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getHeader("X-Trace-Id")).matches("[0-9a-f]{32}");
    }

    @Test
    @DisplayName("요청마다 다른 ID를 만든다")
    void differentPerRequest() throws Exception {
        MockHttpServletResponse r1 = new MockHttpServletResponse();
        MockHttpServletResponse r2 = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), r1, (req, res) -> { });
        filter.doFilter(new MockHttpServletRequest(), r2, (req, res) -> { });

        assertThat(r1.getHeader("X-Trace-Id")).isNotEqualTo(r2.getHeader("X-Trace-Id"));
    }

    @Test
    @DisplayName("체인이 RuntimeException을 던지면 전파하지 않고 500을 보내고 MDC를 비운다")
    void runtimeException_500(CapturedOutput output) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> { throw new IllegalStateException("secret-detail"); };

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getHeader("X-Trace-Id")).matches("[0-9a-f]{32}");
        assertThat(MDC.get("traceId")).isNull();
        assertThat(output.getAll()).contains("[2000] 처리되지 않은 예외: java.lang.IllegalStateException");
    }

    @Test
    @DisplayName("ServletException·IOException도 500으로 처리한다")
    void checkedExceptions_500() throws Exception {
        MockHttpServletResponse r1 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), r1, (req, res) -> { throw new ServletException("x"); });
        MockHttpServletResponse r2 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), r2, (req, res) -> { throw new IOException("x"); });

        assertThat(r1.getStatus()).isEqualTo(500);
        assertThat(r2.getStatus()).isEqualTo(500);
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    @DisplayName("응답이 이미 커밋됐으면 같은 예외를 다시 던지고 MDC는 비운다")
    void committed_rethrow() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        IllegalStateException boom = new IllegalStateException("boom");
        FilterChain chain = (req, res) -> {
            response.setCommitted(true);
            throw boom;
        };

        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest(), response, chain)).isSameAs(boom);
        assertThat(MDC.get("traceId")).isNull();
    }
}
