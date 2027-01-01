package com.devterse.terselog.api.schedule.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;

import static com.devterse.terselog.api.schedule.constants.ScheduleCode.*;

public class ScheduleException extends CustomException {

    private ScheduleException(CodeData codeData) {
        super(codeData);
    }

    // 없거나 남의 일정
    public static ScheduleException notFound() {
        return new ScheduleException(SCHEDULE_NOT_FOUND);
    }

    public static ScheduleException limitExceeded() {
        return new ScheduleException(SCHEDULE_LIMIT_EXCEEDED);
    }

    public static ScheduleException repeatLimitExceeded() {
        return new ScheduleException(SCHEDULE_REPEAT_LIMIT_EXCEEDED);
    }

    public static ScheduleException dateOutOfRange() {
        return new ScheduleException(SCHEDULE_DATE_OUT_OF_RANGE);
    }

    public static ScheduleException reminderMismatch() {
        return new ScheduleException(SCHEDULE_REMINDER_MISMATCH);
    }

    public static ScheduleException searchRangeInvalid() {
        return new ScheduleException(SCHEDULE_SEARCH_RANGE_INVALID);
    }
}
