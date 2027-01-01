package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.schedule.repository.NotificationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 일정 알림 메일의 하루(최근 24시간) 한도. 메일 서비스의 하루 한도(Resend 무료 100통)를 인증 메일과 나눠 쓰므로,
 * 알림이 다 써서 가입·비밀번호 재설정이 막히지 않게 한다. 알림 기록(DB)으로 세어 Redis 장애와 관계없이 지켜진다.
 */
@Component
class ReminderMailLimit {

    private static final Duration WINDOW = Duration.ofDays(1);

    private final NotificationRepository notificationRepository;
    private final int totalLimit;
    private final int userLimit;

    ReminderMailLimit(NotificationRepository notificationRepository,
                      @Value("${app.schedule.mail-daily-limit}") int totalLimit,
                      @Value("${app.schedule.mail-user-daily-limit}") int userLimit) {
        this.notificationRepository = notificationRepository;
        this.totalLimit = totalLimit;
        this.userLimit = userLimit;
    }

    boolean allows(Long userId, LocalDateTime now) {
        LocalDateTime after = now.minus(WINDOW);
        return notificationRepository.countByEmailedTrueAndCreateAtAfterAndUserId(after, userId) < userLimit
                && notificationRepository.countByEmailedTrueAndCreateAtAfter(after) < totalLimit;
    }
}
