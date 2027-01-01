package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.common.mail.TextMailer;
import com.devterse.terselog.api.schedule.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 일정 알림 메일 발송. 비동기라 메일 서버가 느려도 다음 알림이 밀리지 않는다.
 * 다시 보내지는 않고, 실패하면 알림을 놓치지 않게 사이트 목록에 보이게 한다.
 */
@Component
@RequiredArgsConstructor
public class ReminderMailer {

    private static final String PURPOSE = "일정 알림";

    private final TextMailer mailer;
    private final NotificationRepository notificationRepository;
    private final TransactionOperations transaction;

    public boolean isAvailable() {
        return mailer.isAvailable();
    }

    @Async
    public void send(ReminderMail mail) {
        if (!mailer.send(PURPOSE, mail.to(), mail.subject(), mail.text(), mail.userId())) {
            transaction.executeWithoutResult(status -> notificationRepository.showOnSite(mail.notificationId()));
        }
    }
}
