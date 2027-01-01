package com.devterse.terselog.api.schedule.recurrence;

import com.devterse.terselog.api.schedule.constants.ReminderLead;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 알림 하나.
 *
 * @param at   알릴 시각(한국 시간)
 * @param date 알릴 일정의 날짜(반복 일정이면 그중 하루)
 */
public record Reminder(LocalDateTime at, LocalDate date, ReminderLead lead) {
}
