package com.devterse.terselog.api.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;

import static com.devterse.terselog.api.common.constant.ResponseCode.INTERNAL_ERROR;

/**
 * 요청마다 추적 ID(32자 소문자 hex)를 만들어 MDC({@link #MDC_KEY})와 응답 헤더({@link #HEADER})에 싣는다.
 * 같은 값이 {@code ResponseDto.traceId}와 로그 줄(logging.pattern.correlation)에 나가므로,
 * 사용자가 오류 화면의 ID를 알려 주면 그 요청의 로그를 찾을 수 있다.
 *
 * <p>ID는 서버가 항상 새로 만든다. 요청의 {@code X-Trace-Id} 헤더는 읽지 않는다(사용자 입력이 로그·응답에 들어가는
 * 위조·로그 주입 방지).
 *
 * <p>가장 바깥 필터로 등록한다(config의 WebMvcConfig, Observation 필터·Security 체인보다 먼저). 그래야 401/403
 * (SecurityErrorHandler)과 필터 단계 예외에도 ID가 붙는다.
 *
 * <p>필터 단계(JWT 필터 등)에서 전파된 예외는 GlobalExceptionHandler를 거치지 않는다. 그대로 두면 이 필터가 MDC를
 * 지운 뒤 Tomcat이 오류 로그를 남겨 ID가 빠지므로, 여기서 잡아 ID가 있는 상태로 같은 고정 문구로 남기고 500을 보낸다
 * (본문은 지금처럼 Boot 기본 오류 본문). 응답이 이미 커밋됐으면 상태를 바꿀 수 없으므로 다시 던진다.
 */
@Slf4j
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    private static final HexFormat HEX = HexFormat.of();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = newTraceId();
        MDC.put(MDC_KEY, traceId);
        // 체인 전에 넣어 예외 처리·404·401/403 응답에도 남게 한다
        response.setHeader(HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } catch (ServletException | IOException | RuntimeException e) {
            if (response.isCommitted()) {
                throw e;
            }
            // GlobalExceptionHandler와 같은 고정 문구 + 클래스명 + 예외 객체(스택)
            log.error("[{}] 처리되지 않은 예외: {}", INTERNAL_ERROR.getCode(), e.getClass().getName(), e);
            response.sendError(INTERNAL_ERROR.getHttpStatus().value());
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    // UUID.randomUUID()는 전역 SecureRandom 경합이 있어 ThreadLocalRandom을 쓴다(추측 불가가 목적이 아닌 식별용 ID)
    private static String newTraceId() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return HEX.toHexDigits(random.nextLong()) + HEX.toHexDigits(random.nextLong());
    }
}
