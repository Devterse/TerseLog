package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.alert.repository.AlertRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/** 오래된 알림 정리. 보관 기간({@code app.alert.retention})은 메일 하루 한도를 세는 24시간보다 길어야 한다 */
@Slf4j
@Component
public class AlertCleaner {

    private final AlertRepository alertRepository;
    private final Duration retention;

    public AlertCleaner(AlertRepository alertRepository,
                               @Value("${app.alert.retention}") Duration retention) {
        this.alertRepository = alertRepository;
        this.retention = retention;
    }

    @Transactional
    @Scheduled(cron = "${app.alert.cleanup-cron}", zone = "UTC")
    public void cleanUp() {
        long deleted = alertRepository.deleteCreatedBefore(UtcTime.now().minus(retention));
        if (deleted > 0) {
            log.info("오래된 알림 정리: {}개 삭제", deleted);
        }
    }
}
