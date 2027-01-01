package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.recurrence.Reminder;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 일정 알림 메일 한 통. 일정 제목은 사용자가 쓴 글이라 메일 제목에 넣지 않는다 */
record ReminderMail(Long notificationId, Long userId, String to, String subject, String text) {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    static ReminderMail of(Long notificationId, Schedule schedule, Reminder reminder) {
        String when = reminder.date().format(DATE)
                + (schedule.getStartTime() == null ? " 종일" : " " + schedule.getStartTime().format(TIME));
        return new ReminderMail(notificationId, schedule.getUser().getId(), schedule.getUser().getEmail(),
                "[TerseLog] " + headline(reminder.lead()), body(schedule, when));
    }

    private static String headline(ReminderLead lead) {
        return switch (lead) {
            case DAY_OF -> "오늘 일정이 있어요";
            case TEN_MINUTES -> "10분 뒤에 시작하는 일정이 있어요";
            case ONE_HOUR -> "1시간 뒤에 시작하는 일정이 있어요";
            case ONE_DAY -> "내일 일정이 있어요";
        };
    }

    private static String body(Schedule schedule, String when) {
        String memo = schedule.getMemo().isBlank() ? "" : "\n메모: " + schedule.getMemo();
        return """
                %s
                %s%s

                이메일 알림은 TerseLog 설정의 "일정 알림"에서 끌 수 있습니다.
                """.formatted(schedule.getTitle(), when, memo);
    }
}
