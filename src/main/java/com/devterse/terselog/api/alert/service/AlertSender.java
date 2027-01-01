package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.alert.entity.Alert;
import com.devterse.terselog.api.alert.entity.AlertSetting;
import com.devterse.terselog.api.alert.repository.AlertRepository;
import com.devterse.terselog.api.alert.repository.AlertSettingRepository;
import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 회원의 알림 설정에 맞춰 사이트와 이메일로 알린다(docs/alert.md). 알림이 필요한 도메인은 이것만 부른다 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertSender {

    private final AlertRepository alertRepository;
    private final AlertSettingRepository settingRepository;
    private final AlertMailLimit mailLimit;
    private final AlertMailer mailer;

    /**
     * 부르는 쪽 트랜잭션 안에서 알림을 기록하고, 메일은 커밋한 뒤 비동기로 보낸다(롤백되면 아무것도 가지 않는다).
     * 이메일을 켰는데 보낼 수 없으면(한도 초과, SMTP 없음, 미인증 이메일) 알림을 놓치지 않게 사이트에 남긴다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void send(NewAlert request) {
        User user = request.user();
        AlertSetting setting = settingRepository.findById(user.getId()).orElseGet(() -> AlertSetting.defaults(user.getId()));
        if (!setting.isSite() && !setting.isEmail()) {
            return;
        }
        boolean emailed = setting.isEmail() && user.isEmailVerified() && mailer.isAvailable()
                && mailLimit.allows(user.getId(), UtcTime.now());
        Alert saved = alertRepository.save(Alert.builder()
                .user(user)
                .type(request.type())
                .title(request.title())
                .content(request.content())
                .link(request.link())
                .eventDate(request.eventDate())
                .eventTime(request.eventTime())
                .onSite(setting.isSite() || !emailed)
                .emailed(emailed)
                .build());
        if (emailed) {
            mailAfterCommit(new AlertMail(saved.getId(), user.getId(), user.getEmail(), request.mailSubject(), request.mailText()));
        }
    }

    private void mailAfterCommit(AlertMail mail) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    mailer.send(mail);
                } catch (RuntimeException e) {   // 실행기 거부 등. 이미 커밋된 작업을 실패시키지 않는다
                    log.error("알림 메일 발송 예약 실패: alertId={}, 원인={}", mail.alertId(), e.getClass().getSimpleName());
                }
            }
        });
    }
}
