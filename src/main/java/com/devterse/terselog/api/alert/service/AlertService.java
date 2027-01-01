package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.alert.dto.request.AlertSettingEdit;
import com.devterse.terselog.api.alert.dto.response.AlertResponse;
import com.devterse.terselog.api.alert.dto.response.AlertSettingResponse;
import com.devterse.terselog.api.alert.entity.AlertSetting;
import com.devterse.terselog.api.alert.repository.AlertRepository;
import com.devterse.terselog.api.alert.repository.AlertSettingRepository;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 내 알림 목록과 알림 설정. 알림을 만드는 것은 {@link AlertSender}다 */
@Service
@RequiredArgsConstructor
public class AlertService {

    private static final int LIST_SIZE = 30;

    private final AlertRepository alertRepository;
    private final AlertSettingRepository settingRepository;

    /** 최근 알림부터 {@value #LIST_SIZE}개 */
    @Transactional(readOnly = true)
    public List<AlertResponse> getRecent() {
        return alertRepository.findByUserIdAndOnSiteTrueOrderByIdDesc(SecurityUtil.getLoginUserId(), Limit.of(LIST_SIZE))
                .stream().map(AlertResponse::new).toList();
    }

    @Transactional(readOnly = true)
    public long countUnread() {
        return alertRepository.countByUserIdAndOnSiteTrueAndReadFalse(SecurityUtil.getLoginUserId());
    }

    @Transactional
    public void read(Long alertId) {
        alertRepository.markRead(alertId, SecurityUtil.getLoginUserId());
    }

    @Transactional
    public void readAll() {
        alertRepository.markAllRead(SecurityUtil.getLoginUserId());
    }

    @Transactional(readOnly = true)
    public AlertSettingResponse getSetting() {
        Long userId = SecurityUtil.getLoginUserId();
        return AlertSettingResponse.of(settingRepository.findById(userId)
                .orElseGet(() -> AlertSetting.defaults(userId)));
    }

    @Transactional
    public void editSetting(AlertSettingEdit request) {
        settingRepository.save(new AlertSetting(SecurityUtil.getLoginUserId(), request.getSite(), request.getEmail()));
    }

    /** 탈퇴하면 알림과 설정을 지운다(같은 트랜잭션) */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        alertRepository.deleteAllByUserId(event.userId());
        settingRepository.deleteById(event.userId());
    }
}
