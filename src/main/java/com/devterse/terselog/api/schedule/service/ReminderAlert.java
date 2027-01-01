package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.alert.service.NewAlert;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.recurrence.Reminder;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 일정 알림의 문구. 일정 제목은 사용자가 쓴 글이라 메일 제목에 넣지 않는다 */
final class ReminderAlert {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private ReminderAlert() {
    }

    static NewAlert of(Schedule schedule, Reminder reminder) {
        return NewAlert.builder()
                .user(schedule.getUser())
                .type(AlertType.SCHEDULE)
                .title(schedule.getTitle())
                .content(content(reminder.lead()))
                .link("/schedule?date=" + reminder.date())
                .eventDate(reminder.date())
                .eventTime(schedule.getStartTime())
                .mailSubject("[TerseLog] " + mailHeadline(reminder.lead()))
                .mailText(mailText(schedule, reminder))
                .build();
    }

    private static String content(ReminderLead lead) {
        return switch (lead) {
            case DAY_OF -> "오늘 일정이에요";
            case TEN_MINUTES -> "10분 뒤에 시작해요";
            case ONE_HOUR -> "1시간 뒤에 시작해요";
            case ONE_DAY -> "하루 전이에요";
        };
    }

    private static String mailHeadline(ReminderLead lead) {
        return switch (lead) {
            case DAY_OF -> "오늘 일정이 있어요";
            case TEN_MINUTES -> "10분 뒤에 시작하는 일정이 있어요";
            case ONE_HOUR -> "1시간 뒤에 시작하는 일정이 있어요";
            case ONE_DAY -> "내일 일정이 있어요";
        };
    }

    private static String mailText(Schedule schedule, Reminder reminder) {
        String when = reminder.date().format(DATE)
                + (schedule.getStartTime() == null ? " 종일" : " " + schedule.getStartTime().format(TIME));
        String memo = schedule.getMemo().isBlank() ? "" : "\n메모: " + schedule.getMemo();
        return """
                %s
                %s%s

                이메일 알림은 TerseLog 설정의 "일정 알림"에서 끌 수 있습니다.
                """.formatted(schedule.getTitle(), when, memo);
    }
}
