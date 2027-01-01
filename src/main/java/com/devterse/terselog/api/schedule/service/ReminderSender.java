package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.alert.service.AlertSender;
import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.schedule.repository.ScheduleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 1분마다 보낼 차례가 된 일정 알림을 보낸다. 일정마다 따로 트랜잭션으로 행을 잠그고 "알림 기록 + 다음 알림 시각"을 함께 저장하므로,
 * 서버 여러 대가 함께 돌거나 중간에 꺼져도 같은 알림을 두 번 만들지 않는다. 어디로 보낼지는 {@link AlertSender}가 정한다.
 * 한 일정의 실패는 건너뛰고 다음 실행에서 다시 시도한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReminderSender {

    private static final int BATCH_SIZE = 100;

    private final ScheduleRepository scheduleRepository;
    private final AlertSender alertSender;
    private final TransactionOperations transaction;

    @Scheduled(cron = "${app.schedule.reminder-cron}", zone = "UTC")
    public void scheduledSend() {
        try {
            sendDue(UtcTime.now());
        } catch (RuntimeException e) {
            log.error("일정 알림 작업 실패", e);   // 다음 실행에서 다시 시도한다
        }
    }

    void sendDue(LocalDateTime now) {
        long lastId = 0;
        List<Long> batch;
        do {
            batch = scheduleRepository.findDueIds(now, lastId, BATCH_SIZE);
            for (Long scheduleId : batch) {
                lastId = scheduleId;
                sendQuietly(scheduleId, now);
            }
        } while (batch.size() == BATCH_SIZE);
    }

    private void sendQuietly(Long scheduleId, LocalDateTime now) {
        try {
            transaction.executeWithoutResult(status -> scheduleRepository.findByIdForUpdate(scheduleId)
                    .ifPresent(schedule -> schedule.takeDueReminder(now)
                            .ifPresent(reminder -> alertSender.send(ReminderAlert.of(schedule, reminder)))));
        } catch (RuntimeException e) {   // 예외 메시지에 일정 제목이 담길 수 있어 종류만 남긴다
            log.warn("일정 알림 실패 scheduleId={}, 원인={}", scheduleId, e.getClass().getSimpleName());
        }
    }
}
