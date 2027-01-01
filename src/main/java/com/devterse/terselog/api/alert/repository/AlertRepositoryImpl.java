package com.devterse.terselog.api.alert.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;

import static com.devterse.terselog.api.alert.entity.QAlert.alert;

@RequiredArgsConstructor
public class AlertRepositoryImpl implements AlertRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    @Override
    public void markRead(Long id, Long userId) {
        jpaQueryFactory.update(alert).set(alert.read, true)
                .where(alert.id.eq(id), alert.user.id.eq(userId))
                .execute();
    }

    @Override
    public void markAllRead(Long userId) {
        jpaQueryFactory.update(alert).set(alert.read, true)
                .where(alert.user.id.eq(userId), alert.read.isFalse())
                .execute();
    }

    @Override
    public void showOnSite(Long id) {
        jpaQueryFactory.update(alert).set(alert.onSite, true).where(alert.id.eq(id)).execute();
    }

    @Override
    public long deleteCreatedBefore(LocalDateTime cutoff) {
        return jpaQueryFactory.delete(alert).where(alert.createAt.lt(cutoff)).execute();
    }

    @Override
    public void deleteAllByUserId(Long userId) {
        jpaQueryFactory.delete(alert).where(alert.user.id.eq(userId)).execute();
    }
}
