package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAccessor;

import static org.assertj.core.api.Assertions.assertThat;

class JpaAuditingConfigTest {

    @Test
    @DisplayName("작성·수정 시각 공급자는 JVM 시간대와 관계없이 UTC 기준 시각을 준다")
    void utcDateTimeProvider_isUtc() {
        // when
        TemporalAccessor now = new JpaAuditingConfig().utcDateTimeProvider().getNow().orElseThrow();

        // then
        Instant asUtc = ((LocalDateTime) now).toInstant(ZoneOffset.UTC);
        assertThat(Duration.between(asUtc, Instant.now()).abs()).isLessThan(Duration.ofMinutes(1));
    }
}
