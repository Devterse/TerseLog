package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.alert.repository.AlertRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 알림 메일의 하루(최근 24시간) 한도. 메일 서비스의 하루 한도(Resend 무료 100통)를 인증 메일과 나눠 쓰므로,
 * 알림이 다 써서 가입·비밀번호 재설정이 막히지 않게 한다. 알림 기록(DB)으로 세어 Redis 장애와 관계없이 지켜진다.
 */
@Component
class AlertMailLimit {

    private static final Duration WINDOW = Duration.ofDays(1);

    private final AlertRepository alertRepository;
    private final int totalLimit;
    private final int userLimit;

    AlertMailLimit(AlertRepository alertRepository,
                      @Value("${app.alert.mail-daily-limit}") int totalLimit,
                      @Value("${app.alert.mail-user-daily-limit}") int userLimit) {
        this.alertRepository = alertRepository;
        this.totalLimit = totalLimit;
        this.userLimit = userLimit;
    }

    boolean allows(Long userId, LocalDateTime now) {
        LocalDateTime after = now.minus(WINDOW);
        return alertRepository.countByEmailedTrueAndCreateAtAfterAndUserId(after, userId) < userLimit
                && alertRepository.countByEmailedTrueAndCreateAtAfter(after) < totalLimit;
    }
}
