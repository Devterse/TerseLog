package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.schedule.entity.Notification;
import com.devterse.terselog.api.schedule.entity.NotificationSetting;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.recurrence.Reminder;
import com.devterse.terselog.api.schedule.repository.NotificationRepository;
import com.devterse.terselog.api.schedule.repository.NotificationSettingRepository;
import com.devterse.terselog.api.schedule.repository.ScheduleRepository;
import com.devterse.terselog.api.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 1분마다 보낼 차례가 된 일정 알림을 보낸다. 일정마다 따로 트랜잭션으로 행을 잠그고 "알림 기록 + 다음 알림 시각"을 함께 저장하므로,
 * 서버 여러 대가 함께 돌거나 중간에 꺼져도 같은 알림을 두 번 만들지 않는다. 메일은 커밋한 뒤 비동기로 보낸다(실패하면 다시 보내지 않고 사이트에 남긴다).
 * 한 일정의 실패는 건너뛰고 다음 실행에서 다시 시도한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReminderSender {

    private static final int BATCH_SIZE = 100;

    private final ScheduleRepository scheduleRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository settingRepository;
    private final ReminderMailLimit mailLimit;
    private final ReminderMailer mailer;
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
            Optional<ReminderMail> mail = transaction.execute(status -> scheduleRepository.findByIdForUpdate(scheduleId)
                    .flatMap(schedule -> schedule.takeDueReminder(now).flatMap(reminder -> record(schedule, reminder, now))));
            mail.ifPresent(mailer::send);
        } catch (RuntimeException e) {   // 예외 메시지에 일정 제목이 담길 수 있어 종류만 남긴다
            log.warn("일정 알림 실패 scheduleId={}, 원인={}", scheduleId, e.getClass().getSimpleName());
        }
    }

    // 이메일을 켰는데 보낼 수 없으면(한도 초과, SMTP 없음, 미인증 이메일) 알림을 놓치지 않게 사이트에 남긴다
    private Optional<ReminderMail> record(Schedule schedule, Reminder reminder, LocalDateTime now) {
        User user = schedule.getUser();
        NotificationSetting setting = settingRepository.findById(user.getId())
                .orElseGet(() -> NotificationSetting.defaults(user.getId()));
        if (!setting.isSite() && !setting.isEmail()) {
            return Optional.empty();
        }
        boolean emailed = setting.isEmail() && user.isEmailVerified() && mailer.isAvailable() && mailLimit.allows(user.getId(), now);
        Notification saved = notificationRepository.save(Notification.builder()
                .schedule(schedule)
                .eventDate(reminder.date())
                .lead(reminder.lead())
                .onSite(setting.isSite() || !emailed)
                .emailed(emailed)
                .build());
        return emailed ? Optional.of(ReminderMail.of(saved.getId(), schedule, reminder)) : Optional.empty();
    }
}
