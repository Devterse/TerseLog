package com.devterse.terselog.api.schedule.entity;

import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.recurrence.KoreaTime;
import com.devterse.terselog.api.schedule.recurrence.Recurrence;
import com.devterse.terselog.api.schedule.recurrence.Reminder;
import com.devterse.terselog.api.schedule.recurrence.ReminderPlan;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/** 일정. 쓴 사람만 볼 수 있다. 날짜·시각은 한국 시간이고 nextRemindAt만 UTC다 */
@Getter
@Entity
@Table(name = "tb_schedule")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Schedule extends BaseEntity {

    public static final int MAX_PER_USER = 1000;
    // 반복 일정은 조회할 때 날짜마다 펼치므로 따로 적게 둔다
    public static final int MAX_REPEATING_PER_USER = 100;
    public static final int TITLE_MAX_LENGTH = 100;
    public static final int MEMO_MAX_LENGTH = 1000;
    public static final int MIN_YEAR = 2000;
    public static final int MAX_YEAR = 2100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = TITLE_MAX_LENGTH)
    private String title;
    @Column(nullable = false, length = MEMO_MAX_LENGTH)
    private String memo;

    // 반복 일정이면 처음 열리는 날
    @Column(nullable = false)
    private LocalDate startDate;
    // null이면 종일
    private LocalTime startTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "repeat_type", nullable = false)
    private ScheduleRepeat repeat;

    @ElementCollection
    @CollectionTable(name = "tb_schedule_reminder", joinColumns = @JoinColumn(name = "schedule_id"))
    @Column(name = "lead_time", nullable = false)
    @Enumerated(EnumType.STRING)
    private Set<ReminderLead> reminders = new HashSet<>();

    // 다음 알림을 보낼 시각(UTC). 더 보낼 것이 없으면 null
    private LocalDateTime nextRemindAt;

    @Builder
    public Schedule(User user, String title, String memo, Recurrence recurrence, Set<ReminderLead> reminders, LocalDateTime now) {
        this.user = user;
        edit(title, memo, recurrence, reminders, now);
    }

    /** now(UTC)보다 뒤의 알림만 다시 잡는다. 이미 지난 알림 시각은 보내지 않는다 */
    public void edit(String title, String memo, Recurrence recurrence, Set<ReminderLead> reminders, LocalDateTime now) {
        this.title = title;
        this.memo = memo;
        this.startDate = recurrence.startDate();
        this.startTime = recurrence.time();
        this.repeat = recurrence.repeat();
        this.reminders.clear();
        this.reminders.addAll(reminders);
        planNextReminder(now);
    }

    public Recurrence recurrence() {
        return new Recurrence(startDate, startTime, repeat);
    }

    /** now(UTC)까지 보낼 차례가 된 알림을 꺼내고 다음 알림을 잡는다. 보낼 것이 없으면 비어 있다 */
    public Optional<Reminder> takeDueReminder(LocalDateTime now) {
        if (nextRemindAt == null || nextRemindAt.isAfter(now)) {
            return Optional.empty();
        }
        Optional<Reminder> due = plan().due(KoreaTime.fromUtc(nextRemindAt), KoreaTime.fromUtc(now));
        planNextReminder(now);
        return due;
    }

    private void planNextReminder(LocalDateTime now) {
        this.nextRemindAt = plan().nextAfter(KoreaTime.fromUtc(now))
                .map(reminder -> KoreaTime.toUtc(reminder.at()))
                .orElse(null);
    }

    private ReminderPlan plan() {
        return new ReminderPlan(recurrence(), reminders);
    }
}
