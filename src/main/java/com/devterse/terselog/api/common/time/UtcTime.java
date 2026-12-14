package com.devterse.terselog.api.common.time;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 시각 기준 도구. DB(DATETIME, 시간대 없음)에는 서버·JVM 시간대와 관계없이 UTC 기준 시각을 저장하고,
 * 응답에는 {@link Instant}로 내려 JSON에 UTC 표시(예: {@code 2026-12-14T10:00:00Z})가 붙게 한다.
 * 화면 표시 시간대(한국 시간 등)로의 변환은 클라이언트가 한다.
 */
public final class UtcTime {

    private UtcTime() {
    }

    /** DB 저장용 현재 시각(UTC 기준). LocalDateTime.now()는 JVM 기본 시간대를 따르므로 쓰지 않는다 */
    public static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    /** DB에서 읽은 UTC 기준 시각을 응답용 Instant로 바꾼다. null이면 null */
    public static Instant toInstant(LocalDateTime utcDateTime) {
        return utcDateTime == null ? null : utcDateTime.toInstant(ZoneOffset.UTC);
    }
}
