package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.schedule.dto.request.NotificationSettingEdit;
import com.devterse.terselog.api.schedule.dto.response.NotificationResponse;
import com.devterse.terselog.api.schedule.dto.response.NotificationSettingResponse;
import com.devterse.terselog.api.schedule.entity.NotificationSetting;
import com.devterse.terselog.api.schedule.repository.NotificationRepository;
import com.devterse.terselog.api.schedule.repository.NotificationSettingRepository;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 내 알림 목록과 알림 설정. 알림을 만드는 것은 {@link ReminderSender}다 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final int LIST_SIZE = 30;

    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository settingRepository;

    /** 최근 알림부터 {@value #LIST_SIZE}개 */
    @Transactional(readOnly = true)
    public List<NotificationResponse> getRecent() {
        return notificationRepository.findByUserIdAndOnSiteTrueOrderByIdDesc(SecurityUtil.getLoginUserId(), Limit.of(LIST_SIZE))
                .stream().map(NotificationResponse::new).toList();
    }

    @Transactional(readOnly = true)
    public long countUnread() {
        return notificationRepository.countByUserIdAndOnSiteTrueAndReadFalse(SecurityUtil.getLoginUserId());
    }

    @Transactional
    public void read(Long notificationId) {
        notificationRepository.markRead(notificationId, SecurityUtil.getLoginUserId());
    }

    @Transactional
    public void readAll() {
        notificationRepository.markAllRead(SecurityUtil.getLoginUserId());
    }

    @Transactional(readOnly = true)
    public NotificationSettingResponse getSetting() {
        Long userId = SecurityUtil.getLoginUserId();
        return NotificationSettingResponse.of(settingRepository.findById(userId)
                .orElseGet(() -> NotificationSetting.defaults(userId)));
    }

    @Transactional
    public void editSetting(NotificationSettingEdit request) {
        settingRepository.save(new NotificationSetting(SecurityUtil.getLoginUserId(), request.getSite(), request.getEmail()));
    }

    /** 탈퇴하면 알림과 설정을 지운다(같은 트랜잭션) */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        notificationRepository.deleteAllByUserId(event.userId());
        settingRepository.deleteById(event.userId());
    }
}
