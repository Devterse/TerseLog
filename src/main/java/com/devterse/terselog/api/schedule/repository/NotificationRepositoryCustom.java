package com.devterse.terselog.api.schedule.repository;

import java.time.LocalDateTime;

public interface NotificationRepositoryCustom {

    // 남의 알림이거나 이미 읽었으면 아무것도 바뀌지 않는다
    void markRead(Long id, Long userId);

    void markAllRead(Long userId);

    // 메일로만 보내려다 실패한 알림을 사이트 목록에 보인다
    void showOnSite(Long id);

    long deleteCreatedBefore(LocalDateTime cutoff);

    void deleteAllByUserId(Long userId);
}
