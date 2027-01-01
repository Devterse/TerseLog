package com.devterse.terselog.api.schedule.recurrence;

import com.devterse.terselog.api.schedule.constants.ReminderLead;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;

/** 한 일정의 알림 순서(한국 시간). 시각이 같은 알림이 둘이면(매일 종일 일정의 당일과 하루 전) 더 가까운 일정만 알린다 */
public record ReminderPlan(Recurrence recurrence, Set<ReminderLead> leads) {

    /** after보다 뒤에 보낼 첫 알림 */
    public Optional<Reminder> nextAfter(LocalDateTime after) {
        return leads.stream()
                .flatMap(lead -> nextOf(lead, after).stream())
                .min(Comparator.comparing(Reminder::at).thenComparing(reminder -> reminder.lead().getBefore()));
    }

    /**
     * scheduledAt에 보낼 차례였던 알림을 now에 처리할 때 실제로 보낼 것. 서버가 꺼져 여러 개가 밀렸으면 마지막 하나만 보내고,
     * 그 일정이 이미 시작했으면(종일이면 그날이 지났으면) 보내지 않는다.
     */
    public Optional<Reminder> due(LocalDateTime scheduledAt, LocalDateTime now) {
        Optional<Reminder> latest = Optional.empty();
        Optional<Reminder> next = nextAfter(scheduledAt.minusSeconds(1));
        while (next.isPresent() && !next.get().at().isAfter(now)) {
            latest = next;
            next = nextAfter(next.get().at());
        }
        return latest.filter(reminder -> now.isBefore(endOfWait(reminder)));
    }

    private LocalDateTime endOfWait(Reminder reminder) {
        return recurrence.allDay() ? reminder.date().plusDays(1).atStartOfDay() : recurrence.startsAt(reminder.date());
    }

    private Optional<Reminder> nextOf(ReminderLead lead, LocalDateTime after) {
        LocalDateTime startsAfter = after.plus(lead.getBefore());
        return recurrence.firstFrom(startsAfter.toLocalDate())
                .filter(date -> recurrence.startsAt(date).isAfter(startsAfter))
                .or(() -> recurrence.firstFrom(startsAfter.toLocalDate().plusDays(1)))
                .map(date -> new Reminder(recurrence.startsAt(date).minus(lead.getBefore()), date, lead));
    }
}
