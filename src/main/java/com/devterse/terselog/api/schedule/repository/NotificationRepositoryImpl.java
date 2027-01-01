package com.devterse.terselog.api.schedule.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;

import static com.devterse.terselog.api.schedule.entity.QNotification.notification;

@RequiredArgsConstructor
public class NotificationRepositoryImpl implements NotificationRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    @Override
    public void markRead(Long id, Long userId) {
        jpaQueryFactory.update(notification).set(notification.read, true)
                .where(notification.id.eq(id), notification.user.id.eq(userId))
                .execute();
    }

    @Override
    public void markAllRead(Long userId) {
        jpaQueryFactory.update(notification).set(notification.read, true)
                .where(notification.user.id.eq(userId), notification.read.isFalse())
                .execute();
    }

    @Override
    public void showOnSite(Long id) {
        jpaQueryFactory.update(notification).set(notification.onSite, true).where(notification.id.eq(id)).execute();
    }

    @Override
    public long deleteCreatedBefore(LocalDateTime cutoff) {
        return jpaQueryFactory.delete(notification).where(notification.createAt.lt(cutoff)).execute();
    }

    @Override
    public void deleteAllByUserId(Long userId) {
        jpaQueryFactory.delete(notification).where(notification.user.id.eq(userId)).execute();
    }
}
