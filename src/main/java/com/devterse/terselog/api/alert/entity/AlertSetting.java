package com.devterse.terselog.api.alert.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 알림을 어디로 받을지. 바꾼 적이 없으면 행이 없고 {@link #defaults}(둘 다 켬)를 쓴다 */
@Getter
@Entity
@Table(name = "tb_alert_setting")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AlertSetting {

    @Id
    private Long userId;
    @Column(nullable = false)
    private boolean site;
    @Column(nullable = false)
    private boolean email;

    public AlertSetting(Long userId, boolean site, boolean email) {
        this.userId = userId;
        this.site = site;
        this.email = email;
    }

    public static AlertSetting defaults(Long userId) {
        return new AlertSetting(userId, true, true);
    }
}
