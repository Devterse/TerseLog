package com.devterse.terselog.api.schedule.dto.request;

import com.devterse.terselog.api.common.text.TextUtil;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.recurrence.Recurrence;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/** 일정 등록·수정 요청. 날짜·시각은 한국 시간이고 time이 null이면 종일이다. 나머지는 모두 보내야 한다 */
@Getter
public class ScheduleSave {

    @NotBlank(message = "제목을 입력해주세요.")
    @Size(max = Schedule.TITLE_MAX_LENGTH, message = "제목은 {max}자 이하로 입력해주세요.")
    private final String title;

    @NotNull(message = "메모가 필요합니다.")
    @Size(max = Schedule.MEMO_MAX_LENGTH, message = "메모는 {max}자 이하로 입력해주세요.")
    private final String memo;

    @NotNull(message = "날짜를 골라주세요.")
    private final LocalDate date;

    private final LocalTime time;

    @NotNull(message = "반복을 골라주세요.")
    private final ScheduleRepeat repeat;

    // 알림을 받지 않으면 빈 배열
    @NotNull(message = "알림 시간이 필요합니다.")
    private final Set<@NotNull(message = "알림 시간이 올바르지 않습니다.") ReminderLead> reminders;

    @Builder
    public ScheduleSave(String title, String memo, LocalDate date, LocalTime time, ScheduleRepeat repeat, Set<ReminderLead> reminders) {
        this.title = TextUtil.strip(title);
        this.memo = memo;
        this.date = date;
        this.time = time == null ? null : time.truncatedTo(ChronoUnit.MINUTES);
        this.repeat = repeat;
        this.reminders = reminders;
    }

    public Recurrence toRecurrence() {
        return new Recurrence(date, time, repeat);
    }
}
