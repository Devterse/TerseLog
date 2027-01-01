package com.devterse.terselog.api.schedule.repository;

import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.entity.Schedule;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScheduleRepository extends JpaRepository<Schedule, Long>, ScheduleRepositoryCustom {

    long countByUserId(Long userId);

    long countByUserIdAndRepeatNot(Long userId, ScheduleRepeat repeat);
}
