package com.devterse.terselog.api.schedule.repository;

import com.devterse.terselog.api.schedule.entity.Schedule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ScheduleRepositoryCustom {

    // from~to에 열릴 수 있는 일정. 반복 일정은 to 전에 시작했으면 모두 준다(실제로 열리는 날은 Recurrence가 계산)
    List<Schedule> findCandidates(Long userId, LocalDate from, LocalDate to);

    // 남의 일정은 없는 것과 같다(ADMIN도 볼 수 없다). 알림 작업과 동시에 다음 알림을 바꾸지 않게 행을 잠근다
    Optional<Schedule> findMineForUpdate(Long id, Long userId);

    Optional<Schedule> findByIdForUpdate(Long id);

    // 알림을 보낼 차례가 된 일정 id를 afterId 다음부터 id 순으로 limit개
    List<Long> findDueIds(LocalDateTime now, long afterId, int limit);

    // 이 회원의 일정이 아니거나 이미 지워졌으면 0
    long deleteMine(Long id, Long userId);

    long deleteAllByUserId(Long userId);
}
