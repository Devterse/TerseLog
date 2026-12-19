package com.devterse.terselog.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** {@code @Scheduled}를 켠다(글에 쓰이지 않는 이미지 정리 ImageOrphanCleaner, 조회수 반영 PostViewCountFlusher). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
