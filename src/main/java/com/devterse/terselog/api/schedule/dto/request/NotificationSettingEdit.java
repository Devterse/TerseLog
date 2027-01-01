package com.devterse.terselog.api.schedule.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;

@Getter
public class NotificationSettingEdit {

    @NotNull(message = "사이트 알림을 받을지 골라주세요.")
    private final Boolean site;

    @NotNull(message = "이메일 알림을 받을지 골라주세요.")
    private final Boolean email;

    @Builder
    public NotificationSettingEdit(Boolean site, Boolean email) {
        this.site = site;
        this.email = email;
    }
}
