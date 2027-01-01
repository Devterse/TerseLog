package com.devterse.terselog.api.schedule.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.entity.Notification;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** 알림 목록 항목. 제목·날짜·시각(한국 시간, null이면 종일)은 알림을 보낼 때의 값이다 */
@Getter
public class NotificationResponse {

    private final Long id;
    private final String title;
    private final LocalDate date;
    @JsonFormat(pattern = ScheduleResponse.TIME_PATTERN)
    private final LocalTime time;
    private final ReminderLead lead;
    private final boolean read;
    private final Instant createAt;

    public NotificationResponse(Notification notification) {
        this.id = notification.getId();
        this.title = notification.getTitle();
        this.date = notification.getEventDate();
        this.time = notification.getEventTime();
        this.lead = notification.getLead();
        this.read = notification.isRead();
        this.createAt = UtcTime.toInstant(notification.getCreateAt());
    }
}
