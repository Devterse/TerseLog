package com.devterse.terselog.api.schedule.dto.response;

import com.devterse.terselog.api.schedule.entity.NotificationSetting;

public record NotificationSettingResponse(boolean site, boolean email) {

    public static NotificationSettingResponse of(NotificationSetting setting) {
        return new NotificationSettingResponse(setting.isSite(), setting.isEmail());
    }
}
