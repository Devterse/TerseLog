package com.devterse.terselog.api.common.time;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UtcTimeTest {

    @Test
    @DisplayName("now()는 JVM 기본 시간대가 아니라 UTC 기준 현재 시각이다")
    void now_isUtc() {
        // when
        Instant fromUtcTime = UtcTime.toInstant(UtcTime.now());

        // then: UTC로 해석한 값이 실제 현재 순간과 같다(시간대가 섞였다면 몇 시간 차이가 난다)
        assertThat(Duration.between(fromUtcTime, Instant.now()).abs()).isLessThan(Duration.ofMinutes(1));
    }

    @Test
    @DisplayName("toInstant는 DB의 UTC 기준 시각을 같은 순간의 Instant로 바꾸고, null이면 null이다")
    void toInstant() {
        // given
        LocalDateTime utc = LocalDateTime.of(2026, 12, 14, 10, 0, 0);

        // when & then
        assertThat(UtcTime.toInstant(utc)).isEqualTo(Instant.parse("2026-12-14T10:00:00Z"));
        assertThat(UtcTime.toInstant(null)).isNull();
    }

    @Test
    @DisplayName("응답 JSON의 시각에는 UTC 표시(Z)가 붙는다")
    void instant_serializedWithZone() {
        // given
        Instant createAt = UtcTime.toInstant(LocalDateTime.of(2026, 12, 14, 10, 0, 0, 123_456_000));

        // when
        String json = JsonMapper.builder().build().writeValueAsString(Map.of("createAt", createAt));

        // then
        assertThat(json).isEqualTo("{\"createAt\":\"2026-12-14T10:00:00.123456Z\"}");
    }
}
