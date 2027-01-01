package com.devterse.terselog.api.schedule.recurrence;

import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecurrenceTest {

    private static List<LocalDate> between(String start, ScheduleRepeat repeat, String from, String to) {
        return new Recurrence(LocalDate.parse(start), null, repeat).between(LocalDate.parse(from), LocalDate.parse(to));
    }

    @ParameterizedTest(name = "{1}: {0} 시작, {2}~{3}")
    @DisplayName("기간 안에서 열리는 날짜를 양 끝을 포함해 준다")
    @CsvSource({
            "2027-01-14, NONE,    2027-01-14, 2027-01-14, 2027-01-14",
            "2027-01-14, NONE,    2027-01-15, 2027-02-28, ''",
            "2027-01-14, DAILY,   2027-01-10, 2027-01-15, 2027-01-14 2027-01-15",
            "2027-01-14, WEEKLY,  2027-02-01, 2027-02-18, 2027-02-04 2027-02-11 2027-02-18",
            "2027-01-14, MONTHLY, 2027-02-14, 2027-03-14, 2027-02-14 2027-03-14",
            "2020-01-14, YEARLY,  2027-01-01, 2027-01-31, 2027-01-14",
            "2027-01-14, WEEKLY,  2026-12-01, 2027-01-13, ''"
    })
    void between(String start, ScheduleRepeat repeat, String from, String to, String expected) {
        List<LocalDate> dates = Arrays.stream(expected.split(" ")).filter(s -> !s.isBlank()).map(LocalDate::parse).toList();

        assertThat(between(start, repeat, from, to)).isEqualTo(dates);
    }

    @Test
    @DisplayName("매달 31일은 그 달의 마지막 날로 당기고, 31일이 있는 달에는 31일로 돌아온다")
    void monthly_endOfMonth() {
        assertThat(between("2027-01-31", ScheduleRepeat.MONTHLY, "2027-02-01", "2027-05-31"))
                .containsExactly(LocalDate.of(2027, 2, 28), LocalDate.of(2027, 3, 31), LocalDate.of(2027, 4, 30), LocalDate.of(2027, 5, 31));
    }

    @Test
    @DisplayName("2월 29일의 매년 반복은 윤년이 아니면 28일이다")
    void yearly_leapDay() {
        assertThat(between("2024-02-29", ScheduleRepeat.YEARLY, "2027-01-01", "2028-12-31"))
                .containsExactly(LocalDate.of(2027, 2, 28), LocalDate.of(2028, 2, 29));
    }
}
