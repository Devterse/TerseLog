package com.devterse.terselog.api.common.trace;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class MdcTaskDecoratorTest {

    private final MdcTaskDecorator decorator = new MdcTaskDecorator();
    private final ExecutorService single = Executors.newSingleThreadExecutor();

    @AfterEach
    void tearDown() {
        MDC.clear();
        single.shutdownNow();
    }

    private <T> T onWorker(java.util.concurrent.Callable<T> c) throws Exception {
        return single.submit(c).get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("제출 스레드의 MDC가 실행 스레드에 보이고, 실행 후 실행 스레드의 이전 MDC로 돌아간다")
    void propagatesAndRestores() throws Exception {
        onWorker(() -> { MDC.put("traceId", "worker-old"); return null; });
        MDC.put("traceId", "submitted");
        AtomicReference<String> seen = new AtomicReference<>();

        Runnable decorated = decorator.decorate(() -> seen.set(MDC.get("traceId")));
        onWorker(() -> { decorated.run(); return null; });

        assertThat(seen.get()).isEqualTo("submitted");
        assertThat(onWorker(() -> MDC.get("traceId"))).isEqualTo("worker-old");
    }

    @Test
    @DisplayName("제출 스레드의 MDC가 비었으면 실행 스레드에 남은 MDC를 비우고 실행하고, 끝나면 원래 값을 복원한다")
    void emptySubmitted_clearsWorker() throws Exception {
        onWorker(() -> { MDC.put("traceId", "worker-old"); return null; });
        MDC.clear();
        AtomicReference<String> seen = new AtomicReference<>("unset");

        Runnable decorated = decorator.decorate(() -> seen.set(MDC.get("traceId")));
        onWorker(() -> { decorated.run(); return null; });

        assertThat(seen.get()).isNull();
        assertThat(onWorker(() -> MDC.get("traceId"))).isEqualTo("worker-old");
    }

    @Test
    @DisplayName("작업이 예외를 던져도 실행 스레드의 이전 MDC를 복원한다")
    void restoresOnException() throws Exception {
        onWorker(() -> { MDC.put("traceId", "worker-old"); return null; });
        MDC.put("traceId", "submitted");

        Runnable decorated = decorator.decorate(() -> { throw new IllegalStateException("x"); });
        onWorker(() -> {
            try { decorated.run(); } catch (IllegalStateException ignored) { }
            return null;
        });

        assertThat(onWorker(() -> MDC.get("traceId"))).isEqualTo("worker-old");
    }
}
