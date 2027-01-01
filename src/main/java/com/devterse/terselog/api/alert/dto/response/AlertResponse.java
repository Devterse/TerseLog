package com.devterse.terselog.api.alert.dto.response;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.alert.entity.Alert;
import com.devterse.terselog.api.common.time.UtcTime;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** 알림 목록 항목. date·time은 알리는 일이 있는 날짜·시각(한국 시간)이고, 날짜와 관계없는 알림이면 둘 다 null이다 */
@Getter
public class AlertResponse {

    private final Long id;
    private final AlertType type;
    private final String title;
    private final String content;
    private final String link;
    private final LocalDate date;
    @JsonFormat(pattern = "HH:mm")
    private final LocalTime time;   // date가 있는데 null이면 종일
    private final boolean read;
    private final Instant createAt;

    public AlertResponse(Alert alert) {
        this.id = alert.getId();
        this.type = alert.getType();
        this.title = alert.getTitle();
        this.content = alert.getContent();
        this.link = alert.getLink();
        this.date = alert.getEventDate();
        this.time = alert.getEventTime();
        this.read = alert.isRead();
        this.createAt = UtcTime.toInstant(alert.getCreateAt());
    }
}
