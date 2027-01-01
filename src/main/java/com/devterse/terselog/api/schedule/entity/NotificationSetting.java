package com.devterse.terselog.api.schedule.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 일정 알림을 어디로 받을지. 바꾼 적이 없으면 행이 없고 {@link #defaults}(둘 다 켬)를 쓴다 */
@Getter
@Entity
@Table(name = "tb_notification_setting")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationSetting {

    @Id
    private Long userId;
    @Column(nullable = false)
    private boolean site;
    @Column(nullable = false)
    private boolean email;

    public NotificationSetting(Long userId, boolean site, boolean email) {
        this.userId = userId;
        this.site = site;
        this.email = email;
    }

    public static NotificationSetting defaults(Long userId) {
        return new NotificationSetting(userId, true, true);
    }
}
