package com.devterse.terselog.api.schedule.constants;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.Duration;

/** 일정 시작 얼마 전에 알릴지. 종일 일정은 그날 오전 9시를 시작으로 본다({@code Recurrence.startsAt}) */
@Getter
@RequiredArgsConstructor
public enum ReminderLead {
    DAY_OF(Duration.ZERO),
    TEN_MINUTES(Duration.ofMinutes(10)),
    ONE_HOUR(Duration.ofHours(1)),
    ONE_DAY(Duration.ofDays(1));

    private final Duration before;

    /** 당일(DAY_OF)은 종일 일정만, 10분·1시간 전은 시각이 있는 일정만 고를 수 있다 */
    public boolean fits(boolean allDay) {
        return this == ONE_DAY || (this == DAY_OF) == allDay;
    }
}
