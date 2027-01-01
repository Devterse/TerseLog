package com.devterse.terselog.api.schedule.recurrence;

import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;

import static com.devterse.terselog.api.schedule.constants.ReminderLead.*;
import static org.assertj.core.api.Assertions.assertThat;

class ReminderPlanTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 14);

    private static ReminderPlan plan(String time, ScheduleRepeat repeat, ReminderLead... leads) {
        return new ReminderPlan(new Recurrence(DAY, time == null ? null : LocalTime.parse(time), repeat), Set.of(leads));
    }

    private static LocalDateTime at(String dateTime) {
        return LocalDateTime.parse(dateTime);
    }

    @Test
    @DisplayName("고른 시점마다 차례로 알리고, 반복하지 않으면 마지막 뒤에는 없다")
    void next_inOrder() {
        ReminderPlan plan = plan("10:00", ScheduleRepeat.NONE, ONE_DAY, ONE_HOUR, TEN_MINUTES);

        assertThat(plan.nextAfter(at("2027-01-01T00:00"))).contains(new Reminder(at("2027-01-13T10:00"), DAY, ONE_DAY));
        assertThat(plan.nextAfter(at("2027-01-13T10:00"))).contains(new Reminder(at("2027-01-14T09:00"), DAY, ONE_HOUR));
        assertThat(plan.nextAfter(at("2027-01-14T09:00"))).contains(new Reminder(at("2027-01-14T09:50"), DAY, TEN_MINUTES));
        assertThat(plan.nextAfter(at("2027-01-14T09:50"))).isEmpty();
    }

    @Test
    @DisplayName("자정을 넘어가는 알림은 전날에 보낸다")
    void next_crossesMidnight() {
        assertThat(plan("00:05", ScheduleRepeat.DAILY, TEN_MINUTES).nextAfter(at("2027-01-14T23:54")))
                .contains(new Reminder(at("2027-01-14T23:55"), DAY.plusDays(1), TEN_MINUTES));
    }

    @Test
    @DisplayName("종일 일정은 당일과 하루 전 오전 9시에 알린다")
    void allDay() {
        ReminderPlan plan = plan(null, ScheduleRepeat.NONE, DAY_OF, ONE_DAY);

        assertThat(plan.nextAfter(at("2027-01-01T00:00"))).contains(new Reminder(at("2027-01-13T09:00"), DAY, ONE_DAY));
        assertThat(plan.nextAfter(at("2027-01-13T09:00"))).contains(new Reminder(at("2027-01-14T09:00"), DAY, DAY_OF));
    }

    @Test
    @DisplayName("알림을 고르지 않으면 보낼 것이 없다")
    void noLeads() {
        assertThat(plan("10:00", ScheduleRepeat.DAILY).nextAfter(at("2027-01-01T00:00"))).isEmpty();
    }

    @Test
    @DisplayName("제때 처리하면 그 알림을 보낸다")
    void due_onTime() {
        assertThat(plan("10:00", ScheduleRepeat.NONE, ONE_HOUR).due(at("2027-01-14T09:00"), at("2027-01-14T09:00:30")))
                .contains(new Reminder(at("2027-01-14T09:00"), DAY, ONE_HOUR));
    }

    @Test
    @DisplayName("서버가 꺼져 여러 알림이 밀렸으면 마지막 하나만 보낸다")
    void due_onlyLatest() {
        assertThat(plan("10:00", ScheduleRepeat.DAILY, ONE_HOUR, TEN_MINUTES).due(at("2027-01-14T09:00"), at("2027-01-16T09:55")))
                .contains(new Reminder(at("2027-01-16T09:50"), DAY.plusDays(2), TEN_MINUTES));
    }

    @Test
    @DisplayName("이미 시작한 일정의 밀린 알림은 보내지 않는다. 종일 일정은 그날이 끝날 때까지 보낸다")
    void due_alreadyStarted() {
        assertThat(plan("10:00", ScheduleRepeat.NONE, ONE_HOUR).due(at("2027-01-14T09:00"), at("2027-01-14T10:00"))).isEmpty();
        assertThat(plan(null, ScheduleRepeat.NONE, DAY_OF).due(at("2027-01-14T09:00"), at("2027-01-14T23:59"))).isPresent();
        assertThat(plan(null, ScheduleRepeat.NONE, DAY_OF).due(at("2027-01-14T09:00"), at("2027-01-15T00:00"))).isEmpty();
    }
}
