package com.devterse.terselog.api.alert.repository;

import com.devterse.terselog.api.alert.entity.AlertSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertSettingRepository extends JpaRepository<AlertSetting, Long> {
}
