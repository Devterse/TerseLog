package com.devterse.terselog.api.schedule.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ScheduleCode implements CodeData {

    SCHEDULE_RETRIEVED("s000", HttpStatus.OK, "일정을 조회했습니다."),
    SCHEDULE_CREATED("s001", HttpStatus.CREATED, "일정을 추가했습니다."),
    SCHEDULE_UPDATED("s002", HttpStatus.OK, "일정을 수정했습니다."),
    SCHEDULE_DELETED("s003", HttpStatus.OK, "일정을 삭제했습니다."),
    SCHEDULE_NOT_FOUND("s004", HttpStatus.NOT_FOUND, "일정이 없습니다."),
    SCHEDULE_LIMIT_EXCEEDED("s005", HttpStatus.CONFLICT, "일정이 너무 많습니다. 지난 일정을 지운 뒤 다시 시도하세요."),
    SCHEDULE_REPEAT_LIMIT_EXCEEDED("s006", HttpStatus.CONFLICT, "반복하는 일정이 너무 많습니다. 쓰지 않는 반복 일정을 지운 뒤 다시 시도하세요."),
    SCHEDULE_DATE_OUT_OF_RANGE("s007", HttpStatus.BAD_REQUEST, "2000년부터 2100년 사이의 날짜를 골라주세요."),
    SCHEDULE_REMINDER_MISMATCH("s008", HttpStatus.BAD_REQUEST, "이 일정에는 고를 수 없는 알림 시간입니다."),
    SCHEDULE_SEARCH_RANGE_INVALID("s009", HttpStatus.BAD_REQUEST, "조회할 기간이 올바르지 않습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
