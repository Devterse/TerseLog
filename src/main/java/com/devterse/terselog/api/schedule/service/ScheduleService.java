package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.dto.request.ScheduleSave;
import com.devterse.terselog.api.schedule.dto.response.ScheduleResponse;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.exception.ScheduleException;
import com.devterse.terselog.api.schedule.repository.ScheduleRepository;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/** 일정(docs/schedule.md). 모두 로그인한 본인의 것만 다룬다 */
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private static final int MAX_SEARCH_DAYS = 100;
    // 날짜 순, 같은 날은 종일 일정 먼저
    private static final Comparator<ScheduleResponse> CALENDAR_ORDER = Comparator.comparing(ScheduleResponse::getDate)
            .thenComparing(ScheduleResponse::getTime, Comparator.nullsFirst(Comparator.<LocalTime>naturalOrder()))
            .thenComparing(ScheduleResponse::getId);

    private final ScheduleRepository scheduleRepository;
    private final UserRepository userRepository;

    /** from~to(양 끝 포함)의 일정. 반복 일정은 열리는 날마다 하나씩 준다 */
    @Transactional(readOnly = true)
    public List<ScheduleResponse> getBetween(LocalDate from, LocalDate to) {
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) > MAX_SEARCH_DAYS || isOutOfRange(from) || isOutOfRange(to)) {
            throw ScheduleException.searchRangeInvalid();
        }
        return scheduleRepository.findCandidates(SecurityUtil.getLoginUserId(), from, to).stream()
                .flatMap(schedule -> schedule.recurrence().between(from, to).stream()
                        .map(date -> new ScheduleResponse(schedule, date)))
                .sorted(CALENDAR_ORDER)
                .toList();
    }

    // 개수 확인과 저장 사이를 잠그지 않는다. 동시에 저장하면 한도를 조금 넘을 수 있지만 양을 막는 목적에는 충분하다
    @Transactional
    public Long save(ScheduleSave request) {
        validate(request);
        Long userId = SecurityUtil.getLoginUserId();
        if (scheduleRepository.countByUserId(userId) >= Schedule.MAX_PER_USER) {
            throw ScheduleException.limitExceeded();
        }
        if (request.getRepeat() != ScheduleRepeat.NONE) {
            checkRepeatLimit(userId);
        }
        return scheduleRepository.save(Schedule.builder()
                .user(userRepository.getReferenceById(userId))
                .title(request.getTitle())
                .memo(request.getMemo())
                .recurrence(request.toRecurrence())
                .reminders(request.getReminders())
                .now(UtcTime.now())
                .build()).getId();
    }

    /** 반복 일정을 고치면 지난 날을 포함한 모든 날이 함께 바뀐다 */
    @Transactional
    public void edit(Long scheduleId, ScheduleSave request) {
        validate(request);
        Long userId = SecurityUtil.getLoginUserId();
        Schedule schedule = scheduleRepository.findMineForUpdate(scheduleId, userId).orElseThrow(ScheduleException::notFound);
        if (request.getRepeat() != ScheduleRepeat.NONE && schedule.getRepeat() == ScheduleRepeat.NONE) {
            checkRepeatLimit(userId);
        }
        schedule.edit(request.getTitle(), request.getMemo(), request.toRecurrence(), request.getReminders(), UtcTime.now());
    }

    @Transactional
    public void delete(Long scheduleId) {
        if (scheduleRepository.deleteMine(scheduleId, SecurityUtil.getLoginUserId()) == 0) {
            throw ScheduleException.notFound();
        }
    }

    /** 탈퇴하면 일정도 지운다(같은 트랜잭션). 본인만 보던 내용이라 남기지 않는다 */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        scheduleRepository.deleteAllByUserId(event.userId());
    }

    private void checkRepeatLimit(Long userId) {
        if (scheduleRepository.countByUserIdAndRepeatNot(userId, ScheduleRepeat.NONE) >= Schedule.MAX_REPEATING_PER_USER) {
            throw ScheduleException.repeatLimitExceeded();
        }
    }

    private static void validate(ScheduleSave request) {
        if (isOutOfRange(request.getDate())) {
            throw ScheduleException.dateOutOfRange();
        }
        boolean allDay = request.toRecurrence().allDay();
        if (!request.getReminders().stream().allMatch(lead -> lead.fits(allDay))) {
            throw ScheduleException.reminderMismatch();
        }
    }

    private static boolean isOutOfRange(LocalDate date) {
        return date.getYear() < Schedule.MIN_YEAR || date.getYear() > Schedule.MAX_YEAR;
    }
}
