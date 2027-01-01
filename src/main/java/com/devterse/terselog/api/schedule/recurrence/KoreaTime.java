package com.devterse.terselog.api.schedule.recurrence;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** 일정은 한국 날짜·시각으로 적는다. DB의 시각(UTC)과 오갈 때 쓴다 */
public final class KoreaTime {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private KoreaTime() {
    }

    public static LocalDateTime fromUtc(LocalDateTime utc) {
        return utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZONE).toLocalDateTime();
    }

    public static LocalDateTime toUtc(LocalDateTime korea) {
        return korea.atZone(ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
