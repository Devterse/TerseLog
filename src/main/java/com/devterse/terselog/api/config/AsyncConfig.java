package com.devterse.terselog.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * {@code @Async}를 켠다(비밀번호 재설정 메일 발송). 실행기는 Boot가 구성하는 applicationTaskExecutor를 쓴다
 * (spring.task.execution.*).
 */
@Configuration
@EnableAsync
public class AsyncConfig {
}
