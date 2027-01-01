package com.devterse.terselog.api.config;

import com.devterse.terselog.api.common.trace.MdcTaskDecorator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * {@code @Async}를 켠다(인증 메일 AuthMailer, 일정 알림 메일 ReminderMailer). 실행기는 Boot가 구성하는 applicationTaskExecutor를 쓴다
 * (spring.task.execution.*). EmailVerificationService도 커밋 후 인증 토큰 발급(Redis)을 같은 실행기에 넘긴다.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * 요청 스레드의 MDC(요청 추적 ID)를 비동기 작업으로 옮긴다. Boot가 이 빈을 applicationTaskExecutor(@Async,
     * EmailVerificationService의 실행기)와 스케줄러에 자동으로 붙인다(빈이 여럿이면 CompositeTaskDecorator로 묶는다).
     * 스케줄 작업은 제출 시점의 MDC가 비어 있어 빈 MDC로 실행된다.
     */
    @Bean
    public TaskDecorator mdcTaskDecorator() {
        return new MdcTaskDecorator();
    }
}
