package com.devterse.terselog.api.alert.dto.response;

import com.devterse.terselog.api.alert.entity.AlertSetting;

public record AlertSettingResponse(boolean site, boolean email) {

    public static AlertSettingResponse of(AlertSetting setting) {
        return new AlertSettingResponse(setting.isSite(), setting.isEmail());
    }
}
