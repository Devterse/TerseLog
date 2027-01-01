package com.devterse.terselog.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @Scheduled}를 켠다(글에 쓰이지 않는 이미지 정리 ImageOrphanCleaner, 미인증 회원 정리 UnverifiedUserCleaner,
 * 일정 알림 ReminderSender, 오래된 알림 정리 NotificationCleaner).
 * 작업을 추가하면 {@code spring.task.scheduling.pool.size}도 작업 수에 맞춘다.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
