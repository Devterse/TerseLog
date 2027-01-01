package com.devterse.terselog.api.schedule.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum NotificationCode implements CodeData {

    NOTIFICATION_RETRIEVED("n000", HttpStatus.OK, "알림을 조회했습니다."),
    NOTIFICATION_READ("n001", HttpStatus.OK, "알림을 읽었습니다."),
    NOTIFICATION_SETTING_RETRIEVED("n002", HttpStatus.OK, "알림 설정을 조회했습니다."),
    NOTIFICATION_SETTING_UPDATED("n003", HttpStatus.OK, "알림 설정을 바꿨습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
