package com.devterse.terselog.api.schedule.repository;

import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static com.devterse.terselog.api.schedule.entity.QSchedule.schedule;

@RequiredArgsConstructor
public class ScheduleRepositoryImpl implements ScheduleRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    @Override
    public List<Schedule> findCandidates(Long userId, LocalDate from, LocalDate to) {
        return jpaQueryFactory.selectFrom(schedule)
                .where(schedule.user.id.eq(userId),
                        schedule.startDate.loe(to),
                        schedule.repeat.ne(ScheduleRepeat.NONE).or(schedule.startDate.goe(from)))
                .fetch();
    }

    @Override
    public Optional<Schedule> findMineForUpdate(Long id, Long userId) {
        return findForUpdate(schedule.id.eq(id).and(schedule.user.id.eq(userId)));
    }

    @Override
    public Optional<Schedule> findByIdForUpdate(Long id) {
        return findForUpdate(schedule.id.eq(id));
    }

    private Optional<Schedule> findForUpdate(BooleanExpression condition) {
        return Optional.ofNullable(jpaQueryFactory.selectFrom(schedule)
                .where(condition)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchOne());
    }

    @Override
    public List<Long> findDueIds(LocalDateTime now, long afterId, int limit) {
        return jpaQueryFactory.select(schedule.id)
                .from(schedule)
                .where(schedule.nextRemindAt.loe(now), schedule.id.gt(afterId))
                .orderBy(schedule.id.asc())
                .limit(limit)
                .fetch();
    }

    // 고른 알림 시점(tb_schedule_reminder)은 FK의 ON DELETE CASCADE가 함께 지운다
    @Override
    public long deleteMine(Long id, Long userId) {
        return jpaQueryFactory.delete(schedule).where(schedule.id.eq(id), schedule.user.id.eq(userId)).execute();
    }

    @Override
    public long deleteAllByUserId(Long userId) {
        return jpaQueryFactory.delete(schedule).where(schedule.user.id.eq(userId)).execute();
    }
}
