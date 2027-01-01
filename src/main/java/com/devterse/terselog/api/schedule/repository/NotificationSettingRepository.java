package com.devterse.terselog.api.schedule.repository;

import com.devterse.terselog.api.schedule.entity.NotificationSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationSettingRepository extends JpaRepository<NotificationSetting, Long> {
}
