package com.devterse.terselog.api.config;

import com.devterse.terselog.api.common.time.UtcTime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;

/** 작성·수정 시각(BaseEntity)은 JVM 기본 시간대가 아니라 UTC 기준으로 기록한다(UtcTime) */
@Configuration
@EnableJpaAuditing(dateTimeProviderRef = JpaAuditingConfig.UTC_DATE_TIME_PROVIDER)
public class JpaAuditingConfig {

    static final String UTC_DATE_TIME_PROVIDER = "utcDateTimeProvider";

    @Bean(UTC_DATE_TIME_PROVIDER)
    public DateTimeProvider utcDateTimeProvider() {
        return () -> Optional.of(UtcTime.now());
    }
}
