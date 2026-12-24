package com.devterse.terselog.api.common.trace;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/**
 * 작업을 제출한 스레드의 MDC(요청 추적 ID 등)를 실행 스레드로 옮긴다. 실행이 끝나면 실행 스레드의 이전 MDC를 되돌려
 * 풀 스레드 재사용으로 다른 작업에 값이 남지 않게 한다. 제출 스레드의 MDC가 비었으면 비운 상태로 실행한다.
 */
public class MdcTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> submitted = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            setContext(submitted);
            try {
                runnable.run();
            } finally {
                setContext(previous);
            }
        };
    }

    private static void setContext(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
