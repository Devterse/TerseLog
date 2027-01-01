package com.devterse.terselog.api.schedule.recurrence;

import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 일정이 열리는 날짜 계산(한국 시간). 시작일에서 n번째를 바로 구하므로 오래된 반복 일정도 비용이 같다.
 * 그 달에 없는 날(31일, 2월 29일)은 그 달의 마지막 날로 당긴다. 시작일 기준이라 다음 달에는 원래 날짜로 돌아온다.
 *
 * @param time null이면 종일
 */
public record Recurrence(LocalDate startDate, LocalTime time, ScheduleRepeat repeat) {

    /** 종일 일정은 이 시각에 시작하는 것으로 보고 알린다 */
    private static final LocalTime ALL_DAY_STARTS_AT = LocalTime.of(9, 0);

    public boolean allDay() {
        return time == null;
    }

    public LocalDateTime startsAt(LocalDate date) {
        return date.atTime(allDay() ? ALL_DAY_STARTS_AT : time);
    }

    /** from부터 to까지(양 끝 포함) 열리는 날짜 */
    public List<LocalDate> between(LocalDate from, LocalDate to) {
        List<LocalDate> dates = new ArrayList<>();
        Optional<LocalDate> date = firstFrom(from);
        while (date.isPresent() && !date.get().isAfter(to)) {
            dates.add(date.get());
            date = firstFrom(date.get().plusDays(1));
        }
        return dates;
    }

    /** from이거나 그 뒤인 첫 날짜. 반복하지 않는데 이미 지났으면 없다 */
    public Optional<LocalDate> firstFrom(LocalDate from) {
        if (!startDate.isBefore(from)) {
            return Optional.of(startDate);
        }
        return unit().map(unit -> {
            // 달의 끝으로 당긴 날짜 때문에 한 번 적게 셀 수 있어 from에 닿을 때까지 더한다(많아야 한두 번)
            long count = unit.between(startDate, from);
            while (startDate.plus(count, unit).isBefore(from)) {
                count++;
            }
            return startDate.plus(count, unit);
        });
    }

    private Optional<ChronoUnit> unit() {
        return switch (repeat) {
            case NONE -> Optional.empty();
            case DAILY -> Optional.of(ChronoUnit.DAYS);
            case WEEKLY -> Optional.of(ChronoUnit.WEEKS);
            case MONTHLY -> Optional.of(ChronoUnit.MONTHS);
            case YEARLY -> Optional.of(ChronoUnit.YEARS);
        };
    }
}
