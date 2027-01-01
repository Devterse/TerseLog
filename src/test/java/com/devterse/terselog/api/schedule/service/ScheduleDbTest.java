package com.devterse.terselog.api.schedule.service;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.alert.service.AlertSender;
import com.devterse.terselog.api.alert.service.NewAlert;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleCode;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.dto.request.ScheduleSave;
import com.devterse.terselog.api.schedule.dto.response.ScheduleResponse;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.exception.ScheduleException;
import com.devterse.terselog.api.schedule.recurrence.Recurrence;
import com.devterse.terselog.api.schedule.repository.ScheduleRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 일정 저장과 알릴 차례를 실제 JPA·MariaDB로 확인한다. 알림을 어디로 보내는지는 AlertDbTest가 본다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, ScheduleService.class, ReminderSender.class})
class ScheduleDbTest {

    // 충분히 먼 미래의 날짜라 등록할 때의 실제 시각과 관계없이 알림이 잡힌다
    private static final LocalDate DAY = LocalDate.of(2090, 3, 10);
    private static final LocalTime TEN = LocalTime.of(10, 0);
    // 한국 10:00의 1시간 전 = UTC 00:00
    private static final LocalDateTime ONE_HOUR_BEFORE = DAY.atStartOfDay();

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired ScheduleService scheduleService;
    @Autowired ReminderSender sender;
    @Autowired ScheduleRepository scheduleRepository;
    @MockitoBean AlertSender alertSender;

    User me;
    User other;

    @BeforeEach
    void setUp() {
        me = newUser();
        other = newUser();
        em.flush();
        TestAuth.login(me.getId(), Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw")
                .roles(Set.of(Role.USER)).build());
    }

    private static ScheduleSave request(String title, LocalDate date, LocalTime time, ScheduleRepeat repeat, ReminderLead... leads) {
        return ScheduleSave.builder().title(title).memo("메모").date(date).time(time).repeat(repeat).reminders(Set.of(leads)).build();
    }

    private Long save(ScheduleSave request) {
        Long id = scheduleService.save(request);
        flushAndClear();
        return id;
    }

    private Long saveWithReminder(String title) {
        return save(request(title, DAY, TEN, ScheduleRepeat.NONE, ReminderLead.ONE_HOUR));
    }

    private void persist(User owner, int count, ScheduleRepeat repeat) {
        for (int i = 0; i < count; i++) {
            em.persist(Schedule.builder().user(em.getReference(User.class, owner.getId())).title("t").memo("")
                    .recurrence(new Recurrence(DAY, null, repeat)).reminders(Set.of()).now(ONE_HOUR_BEFORE).build());
        }
        flushAndClear();
    }

    private void send(LocalDateTime now) {
        sender.sendDue(now);
        flushAndClear();
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private static void assertFails(ThrowingCallable call, ScheduleCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ScheduleException.class, ex -> assertThat(ex.getCodeData()).isEqualTo(code));
    }

    @Test
    @DisplayName("저장한 그대로 다시 읽고, 수정하면 모든 값이 바뀐다")
    void saveAndEdit() {
        Long id = save(request("치과", DAY, LocalTime.of(0, 30), ScheduleRepeat.NONE, ReminderLead.ONE_DAY, ReminderLead.ONE_HOUR));
        ScheduleResponse saved = scheduleService.getBetween(DAY, DAY).getFirst();
        assertThat(saved.getTime()).as("시간대 변환 없이 그대로").isEqualTo(LocalTime.of(0, 30));
        assertThat(saved.getReminders()).containsExactly(ReminderLead.ONE_HOUR, ReminderLead.ONE_DAY);

        scheduleService.edit(id, request("여행", DAY.plusDays(1), null, ScheduleRepeat.WEEKLY, ReminderLead.DAY_OF));
        flushAndClear();

        assertThat(scheduleService.getBetween(DAY, DAY)).isEmpty();
        List<ScheduleResponse> edited = scheduleService.getBetween(DAY, DAY.plusDays(8));
        assertThat(edited).extracting(ScheduleResponse::getDate).containsExactly(DAY.plusDays(1), DAY.plusDays(8));
        assertThat(edited.getLast()).satisfies(s -> {
            assertThat(s.getTitle()).isEqualTo("여행");
            assertThat(s.getTime()).isNull();
            assertThat(s.getStartDate()).isEqualTo(DAY.plusDays(1));
            assertThat(s.getReminders()).containsExactly(ReminderLead.DAY_OF);
        });
    }

    @Test
    @DisplayName("목록은 내 것만 날짜 순으로, 같은 날은 종일 먼저 시각 순으로 준다")
    void list_onlyMineInCalendarOrder() {
        save(request("저녁", DAY, LocalTime.of(19, 0), ScheduleRepeat.NONE));
        save(request("아침", DAY, LocalTime.of(8, 0), ScheduleRepeat.NONE));
        save(request("종일", DAY, null, ScheduleRepeat.NONE));
        save(request("지난 매일", DAY.minusDays(30), TEN, ScheduleRepeat.DAILY));
        persist(other, 1, ScheduleRepeat.DAILY);

        assertThat(scheduleService.getBetween(DAY, DAY.plusDays(1))).extracting(ScheduleResponse::getTitle)
                .containsExactly("종일", "아침", "지난 매일", "저녁", "지난 매일");
    }

    @Test
    @DisplayName("기간이 거꾸로거나 100일을 넘거나 날짜가 범위 밖이면 400이다")
    void invalidRange() {
        assertFails(() -> scheduleService.getBetween(DAY, DAY.minusDays(1)), ScheduleCode.SCHEDULE_SEARCH_RANGE_INVALID);
        assertFails(() -> scheduleService.getBetween(DAY, DAY.plusDays(101)), ScheduleCode.SCHEDULE_SEARCH_RANGE_INVALID);
        assertFails(() -> scheduleService.getBetween(LocalDate.MIN, LocalDate.MAX), ScheduleCode.SCHEDULE_SEARCH_RANGE_INVALID);
        assertFails(() -> save(request("t", LocalDate.of(12026, 1, 1), null, ScheduleRepeat.NONE)), ScheduleCode.SCHEDULE_DATE_OUT_OF_RANGE);
    }

    @Test
    @DisplayName("종일 일정에 1시간 전, 시각이 있는 일정에 당일 알림은 고를 수 없다")
    void reminderMismatch() {
        assertFails(() -> save(request("t", DAY, null, ScheduleRepeat.NONE, ReminderLead.ONE_HOUR)), ScheduleCode.SCHEDULE_REMINDER_MISMATCH);
        assertFails(() -> save(request("t", DAY, TEN, ScheduleRepeat.NONE, ReminderLead.DAY_OF)), ScheduleCode.SCHEDULE_REMINDER_MISMATCH);
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    @DisplayName("남의 일정은 관리자라도 보거나 수정·삭제할 수 없다(404)")
    void othersSchedule_notFound(Role role) {
        Long id = saveWithReminder("비밀");
        TestAuth.login(other.getId(), role);

        assertThat(scheduleService.getBetween(DAY, DAY)).isEmpty();
        assertFails(() -> scheduleService.edit(id, request("x", DAY, null, ScheduleRepeat.NONE)), ScheduleCode.SCHEDULE_NOT_FOUND);
        assertFails(() -> scheduleService.delete(id), ScheduleCode.SCHEDULE_NOT_FOUND);
        assertThat(scheduleRepository.findById(id)).get().extracting(Schedule::getTitle).isEqualTo("비밀");
    }

    @Test
    @DisplayName("일정을 지우면 고른 알림 시간도 함께 지워진다")
    void delete() {
        Long id = saveWithReminder("치과");

        scheduleService.delete(id);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tb_schedule_reminder WHERE schedule_id = ?", Long.class, id)).isZero();
        assertFails(() -> scheduleService.delete(id), ScheduleCode.SCHEDULE_NOT_FOUND);
    }

    @Test
    @DisplayName("반복 일정은 한도까지만 등록되고, 반복하지 않는 일정을 반복으로 바꾸는 것도 막는다. 있던 반복 일정은 고칠 수 있다")
    void repeatLimit() {
        persist(me, Schedule.MAX_REPEATING_PER_USER - 1, ScheduleRepeat.DAILY);
        Long last = save(request("마지막", DAY, null, ScheduleRepeat.WEEKLY));
        Long once = save(request("한 번", DAY, null, ScheduleRepeat.NONE));

        assertFails(() -> save(request("넘침", DAY, null, ScheduleRepeat.DAILY)), ScheduleCode.SCHEDULE_REPEAT_LIMIT_EXCEEDED);
        assertFails(() -> scheduleService.edit(once, request("한 번", DAY, null, ScheduleRepeat.DAILY)), ScheduleCode.SCHEDULE_REPEAT_LIMIT_EXCEEDED);
        scheduleService.edit(last, request("마지막", DAY, null, ScheduleRepeat.MONTHLY));
    }

    @Test
    @DisplayName("전체 한도를 넘으면 409다")
    void limit() {
        persist(me, Schedule.MAX_PER_USER, ScheduleRepeat.NONE);

        assertFails(() -> saveWithReminder("넘침"), ScheduleCode.SCHEDULE_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("알림 시각이 되면 한 번만, 보낼 문구와 누르면 열 주소를 담아 부탁한다")
    void send_once() {
        saveWithReminder("치과");

        send(ONE_HOUR_BEFORE.minusSeconds(1));
        verify(alertSender, never()).send(any());
        send(ONE_HOUR_BEFORE);
        send(ONE_HOUR_BEFORE);
        send(ONE_HOUR_BEFORE.plusMinutes(1));

        assertThat(sentAlerts(1)).singleElement().satisfies(alert -> {
            assertThat(alert.user().getId()).isEqualTo(me.getId());
            assertThat(alert.type()).isEqualTo(AlertType.SCHEDULE);
            assertThat(alert.title()).isEqualTo("치과");
            assertThat(alert.content()).isEqualTo("1시간 뒤에 시작해요");
            assertThat(alert.link()).isEqualTo("/schedule?date=2090-03-10");
            assertThat(alert.eventDate()).isEqualTo(DAY);
            assertThat(alert.eventTime()).isEqualTo(TEN);
            assertThat(alert.mailSubject()).isEqualTo("[TerseLog] 1시간 뒤에 시작하는 일정이 있어요");
            assertThat(alert.mailText()).contains("치과\n3월 10일 금요일 10:00\n메모: 메모");
        });
    }

    private List<NewAlert> sentAlerts(int count) {
        ArgumentCaptor<NewAlert> alerts = ArgumentCaptor.forClass(NewAlert.class);
        verify(alertSender, times(count)).send(alerts.capture());
        return alerts.getAllValues();
    }

    @Test
    @DisplayName("반복 일정은 다음 날짜의 알림을 이어서 보낸다")
    void send_repeating() {
        save(request("운동", DAY, TEN, ScheduleRepeat.WEEKLY, ReminderLead.ONE_HOUR));

        send(ONE_HOUR_BEFORE);
        send(ONE_HOUR_BEFORE.plusDays(1));
        send(ONE_HOUR_BEFORE.plusDays(7));

        assertThat(sentAlerts(2)).extracting(NewAlert::eventDate).containsExactly(DAY, DAY.plusDays(7));
    }

    @Test
    @DisplayName("수정하면 옛 시각에는 알리지 않고 새 시각에 알린다")
    void send_afterEdit() {
        Long id = saveWithReminder("치과");
        scheduleService.edit(id, request("치과", DAY.plusDays(1), TEN, ScheduleRepeat.NONE, ReminderLead.ONE_HOUR));
        flushAndClear();

        send(ONE_HOUR_BEFORE);
        verify(alertSender, never()).send(any());
        send(ONE_HOUR_BEFORE.plusDays(1));
        assertThat(sentAlerts(1)).extracting(NewAlert::eventDate).containsExactly(DAY.plusDays(1));
    }

    @Test
    @DisplayName("이미 지난 일정을 적으면 알림이 잡히지 않는다")
    void pastSchedule_noReminder() {
        Long id = save(request("지난 일", LocalDate.of(2020, 1, 1), TEN, ScheduleRepeat.NONE, ReminderLead.ONE_HOUR));

        assertThat(scheduleRepository.findById(id)).get().extracting(Schedule::getNextRemindAt).isNull();
    }

    @Test
    @DisplayName("탈퇴하면 그 회원의 일정만 지워진다")
    void withdraw() {
        saveWithReminder("치과");
        persist(other, 1, ScheduleRepeat.NONE);

        events.publishEvent(new UserWithdrawnEvent(me.getId()));
        flushAndClear();

        assertThat(scheduleRepository.countByUserId(me.getId())).isZero();
        assertThat(scheduleRepository.countByUserId(other.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("달력·알림 작업 쿼리는 각자의 인덱스를 쓴다")
    void indexes() {
        persist(me, 50, ScheduleRepeat.NONE);
        persist(other, 200, ScheduleRepeat.NONE);

        assertThat(explain("SELECT * FROM tb_schedule WHERE user_id = ? AND start_date <= '2000-01-01' AND (repeat_type <> 'NONE' OR start_date >= '1999-01-01')", me.getId()))
                .containsEntry("key", "idx_schedule_user_date");
        assertThat(explain("SELECT id FROM tb_schedule WHERE next_remind_at <= ? AND id > 0 ORDER BY id LIMIT 100", ONE_HOUR_BEFORE))
                .containsEntry("key", "idx_schedule_next_remind");
    }

    private Map<String, Object> explain(String sql, Object arg) {
        return jdbc.queryForList("EXPLAIN " + sql, arg).getFirst();
    }
}
