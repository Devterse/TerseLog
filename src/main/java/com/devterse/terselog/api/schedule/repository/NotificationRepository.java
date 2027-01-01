package com.devterse.terselog.api.schedule.repository;

import com.devterse.terselog.api.schedule.entity.Notification;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long>, NotificationRepositoryCustom {

    List<Notification> findByUserIdAndOnSiteTrueOrderByIdDesc(Long userId, Limit limit);

    long countByUserIdAndOnSiteTrueAndReadFalse(Long userId);

    // 메일 한도용. create_at 인덱스로 하루 치만 읽는다
    long countByEmailedTrueAndCreateAtAfter(LocalDateTime after);

    long countByEmailedTrueAndCreateAtAfterAndUserId(LocalDateTime after, Long userId);
}
