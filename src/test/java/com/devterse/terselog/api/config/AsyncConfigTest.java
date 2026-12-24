package com.devterse.terselog.api.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.task.AsyncTaskExecutor;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
            .withUserConfiguration(AsyncConfig.class);

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    @DisplayName("applicationTaskExecutor에 제출한 작업에서 제출 스레드의 traceId가 보인다")
    void executorPropagatesTraceId() {
        runner.run(context -> {
            AsyncTaskExecutor executor = context.getBean("applicationTaskExecutor", AsyncTaskExecutor.class);
            MDC.put("traceId", "abc123");
            AtomicReference<String> seen = new AtomicReference<>();

            executor.submit(() -> seen.set(MDC.get("traceId"))).get(5, TimeUnit.SECONDS);

            assertThat(seen.get()).isEqualTo("abc123");
        });
    }
}
