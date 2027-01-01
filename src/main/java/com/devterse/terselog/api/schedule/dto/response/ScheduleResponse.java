package com.devterse.terselog.api.schedule.dto.response;

import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 달력의 일정 하나. 반복 일정은 열리는 날마다 하나씩이고 id는 같다. 날짜·시각은 한국 시간이다 */
@Getter
public class ScheduleResponse {

    public static final String TIME_PATTERN = "HH:mm";

    private final Long id;
    private final String title;
    private final String memo;
    private final LocalDate date;
    private final LocalDate startDate;   // 반복 일정이 처음 열리는 날(수정 화면용). 반복하지 않으면 date와 같다
    @JsonFormat(pattern = TIME_PATTERN)
    private final LocalTime time;        // null이면 종일
    private final ScheduleRepeat repeat;
    private final List<ReminderLead> reminders;

    public ScheduleResponse(Schedule schedule, LocalDate date) {
        this.id = schedule.getId();
        this.title = schedule.getTitle();
        this.memo = schedule.getMemo();
        this.date = date;
        this.startDate = schedule.getStartDate();
        this.time = schedule.getStartTime();
        this.repeat = schedule.getRepeat();
        this.reminders = schedule.getReminders().stream().sorted().toList();
    }
}
