package com.devterse.terselog.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * {@code @Async}를 켠다(PasswordResetMailer·EmailVerificationMailer의 메일 발송). 실행기는 Boot가 구성하는 applicationTaskExecutor를 쓴다
 * (spring.task.execution.*). EmailVerificationService도 커밋 후 인증 토큰 발급(Redis)을 같은 실행기에 넘긴다.
 */
@Configuration
@EnableAsync
public class AsyncConfig {
}
