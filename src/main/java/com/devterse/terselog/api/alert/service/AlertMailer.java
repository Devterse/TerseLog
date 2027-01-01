package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.common.mail.TextMailer;
import com.devterse.terselog.api.alert.repository.AlertRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 알림 메일 발송. 비동기라 메일 서버가 느려도 다음 알림이 밀리지 않는다.
 * 다시 보내지는 않고, 실패하면 알림을 놓치지 않게 사이트 목록에 보이게 한다.
 */
@Component
@RequiredArgsConstructor
public class AlertMailer {

    private static final String PURPOSE = "알림";

    private final TextMailer mailer;
    private final AlertRepository alertRepository;
    private final TransactionOperations transaction;

    public boolean isAvailable() {
        return mailer.isAvailable();
    }

    @Async
    public void send(AlertMail mail) {
        if (!mailer.send(PURPOSE, mail.to(), mail.subject(), mail.text(), mail.userId())) {
            transaction.executeWithoutResult(status -> alertRepository.showOnSite(mail.alertId()));
        }
    }
}
