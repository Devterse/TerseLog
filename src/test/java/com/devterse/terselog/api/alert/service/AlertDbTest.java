package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.alert.dto.request.AlertSettingEdit;
import com.devterse.terselog.api.alert.dto.response.AlertResponse;
import com.devterse.terselog.api.alert.entity.Alert;
import com.devterse.terselog.api.alert.repository.AlertRepository;
import com.devterse.terselog.api.alert.repository.AlertSettingRepository;
import com.devterse.terselog.api.common.mail.TextMailer;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 알림 보내기와 목록·설정을 실제 JPA·MariaDB로 확인한다. 테스트 후 롤백된다. */
@DataJpaTest(properties = {"app.alert.mail-daily-limit=3", "app.alert.mail-user-daily-limit=2"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, AlertService.class, AlertSender.class, AlertMailLimit.class, AlertCleaner.class})
class AlertDbTest {

    private static final LocalDate DAY = LocalDate.of(2090, 3, 10);

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired AlertSender sender;
    @Autowired AlertService alertService;
    @Autowired AlertCleaner cleaner;
    @Autowired AlertRepository alertRepository;
    @Autowired AlertSettingRepository settingRepository;
    @Autowired TransactionOperations transaction;
    @MockitoBean AlertMailer mailer;

    User me;
    User other;

    @BeforeEach
    void setUp() {
        me = newUser(true);
        other = newUser(true);
        TestAuth.login(me.getId(), Role.USER);
        given(mailer.isAvailable()).willReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User newUser(boolean verified) {
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw")
                .roles(Set.of(Role.USER)).emailVerified(verified).build());
        em.flush();
        return user;
    }

    private static NewAlert.NewAlertBuilder alert(User user, String title) {
        return NewAlert.builder().user(user).type(AlertType.SCHEDULE).title(title).content("1시간 뒤에 시작해요")
                .link("/schedule?date=2090-03-10").eventDate(DAY).eventTime(LocalTime.of(10, 0))
                .mailSubject("메일 제목").mailText("메일 본문");
    }

    private void send(User user, String title) {
        sender.send(alert(user, title).build());
        flushAndClear();
    }

    // 테스트 트랜잭션은 커밋되지 않으므로 커밋 뒤에 할 일을 직접 부른다
    private static void commit() {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.initSynchronization();
        synchronizations.forEach(TransactionSynchronization::afterCommit);
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private void editSetting(boolean site, boolean email) {
        alertService.editSetting(AlertSettingEdit.builder().site(site).email(email).build());
        flushAndClear();
    }

    private AlertMail sentMail() {
        ArgumentCaptor<AlertMail> mail = ArgumentCaptor.forClass(AlertMail.class);
        verify(mailer).send(mail.capture());
        return mail.getValue();
    }

    @Test
    @DisplayName("받은 내용을 그대로 사이트에 남기고, 메일은 커밋한 뒤에 보낸다")
    void send() {
        send(me, "치과");

        assertThat(alertService.getRecent()).singleElement().satisfies(a -> {
            assertThat(a.getType()).isEqualTo(AlertType.SCHEDULE);
            assertThat(a.getTitle()).isEqualTo("치과");
            assertThat(a.getContent()).isEqualTo("1시간 뒤에 시작해요");
            assertThat(a.getLink()).isEqualTo("/schedule?date=2090-03-10");
            assertThat(a.getDate()).isEqualTo(DAY);
            assertThat(a.getTime()).isEqualTo(LocalTime.of(10, 0));
            assertThat(a.isRead()).isFalse();
        });
        verify(mailer, never()).send(any());
        commit();
        AlertMail mail = sentMail();
        assertThat(mail.to()).isEqualTo(me.getEmail());
        assertThat(mail.subject()).isEqualTo("메일 제목");
        assertThat(mail.text()).isEqualTo("메일 본문");
    }

    @Test
    @DisplayName("날짜와 관계없는 알림도 보낼 수 있다")
    void send_withoutDate() {
        sender.send(alert(me, "날짜 없음").eventDate(null).eventTime(null).build());
        flushAndClear();

        assertThat(alertService.getRecent()).singleElement().satisfies(a -> {
            assertThat(a.getDate()).isNull();
            assertThat(a.getTime()).isNull();
        });
    }

    @Test
    @DisplayName("메일을 맡기지 못해도 커밋된 작업은 실패하지 않는다")
    void mailRejected_doesNotFail() {
        willThrow(new TaskRejectedException("full")).given(mailer).send(any());
        send(me, "치과");

        commit();

        assertThat(alertService.countUnread()).isEqualTo(1);
    }

    @Test
    @DisplayName("알림 설정은 처음에 둘 다 켜져 있고, 끈 쪽으로는 보내지 않는다")
    void settings() {
        assertThat(alertService.getSetting().site()).isTrue();
        assertThat(alertService.getSetting().email()).isTrue();

        editSetting(true, false);
        send(me, "사이트만");
        commit();
        verify(mailer, never()).send(any());
        assertThat(alertService.countUnread()).isEqualTo(1);

        editSetting(false, true);
        send(me, "메일만");
        commit();
        verify(mailer).send(any());
        assertThat(alertService.getRecent()).extracting(AlertResponse::getTitle).containsExactly("사이트만");

        editSetting(false, false);
        send(me, "둘 다 끔");
        assertThat(alertRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("회원 한 명의 하루 메일 한도를 넘으면 메일 대신 사이트에만 알린다(사이트를 꺼 두었어도)")
    void mailLimit_user() {
        editSetting(false, true);
        for (int i = 0; i < 3; i++) {
            send(me, "알림" + i);
        }
        commit();

        verify(mailer, times(2)).send(any());
        assertThat(alertService.getRecent()).extracting(AlertResponse::getTitle).containsExactly("알림2");
    }

    @Test
    @DisplayName("모든 회원의 하루 메일 한도를 함께 센다")
    void mailLimit_total() {
        for (User user : List.of(me, other)) {
            send(user, "a");
            send(user, "b");
        }
        commit();

        verify(mailer, times(3)).send(any());
        assertThat(alertRepository.count()).isEqualTo(4);
    }

    @Test
    @DisplayName("인증하지 않은 이메일로는 보내지 않는다")
    void unverifiedEmail_noMail() {
        User unverified = newUser(false);
        TestAuth.login(unverified.getId(), Role.USER);
        send(unverified, "치과");
        commit();

        verify(mailer, never()).send(any());
        assertThat(alertService.countUnread()).isEqualTo(1);
    }

    @Test
    @DisplayName("사이트 알림을 꺼 둔 회원에게 보낸 메일이 실패하면 사이트에 남긴다")
    void mailFailure_showsOnSite() {
        editSetting(false, true);
        send(me, "메일 고장");
        commit();
        assertThat(alertService.getRecent()).isEmpty();

        TextMailer broken = mock(TextMailer.class);   // send가 false를 돌려준다
        new AlertMailer(broken, alertRepository, transaction).send(sentMail());
        flushAndClear();

        assertThat(alertService.getRecent()).extracting(AlertResponse::getTitle).containsExactly("메일 고장");
    }

    @Test
    @DisplayName("읽음은 내 알림에만 적용된다")
    void read_onlyMine() {
        send(me, "a");
        send(me, "b");
        Long id = alertService.getRecent().getFirst().getId();

        TestAuth.login(other.getId(), Role.ADMIN);
        alertService.read(id);
        alertService.readAll();
        assertThat(alertService.getRecent()).isEmpty();

        TestAuth.login(me.getId(), Role.USER);
        assertThat(alertService.countUnread()).isEqualTo(2);
        alertService.read(id);
        assertThat(alertService.countUnread()).isEqualTo(1);
        alertService.readAll();
        assertThat(alertService.countUnread()).isZero();
    }

    @Test
    @DisplayName("보관 기간이 지난 알림만 지운다")
    void cleanUp() {
        send(me, "오래된 것");
        send(me, "새것");
        jdbc.update("UPDATE tb_alert SET create_at = create_at - INTERVAL 91 DAY WHERE title = '오래된 것'");

        cleaner.cleanUp();

        assertThat(alertRepository.findAll()).extracting(Alert::getTitle).containsExactly("새것");
    }

    @Test
    @DisplayName("탈퇴하면 그 회원의 알림과 설정만 지워진다")
    void withdraw() {
        editSetting(true, false);
        send(me, "내 것");
        send(other, "남의 것");

        events.publishEvent(new UserWithdrawnEvent(me.getId()));
        flushAndClear();

        assertThat(alertRepository.findAll()).extracting(Alert::getTitle).containsExactly("남의 것");
        assertThat(settingRepository.existsById(me.getId())).isFalse();
    }

    @Test
    @DisplayName("설정을 바꾼 적이 없는 회원도 탈퇴할 수 있다")
    void withdraw_withoutSetting() {
        events.publishEvent(new UserWithdrawnEvent(me.getId()));
    }

    @Test
    @DisplayName("알림 목록 쿼리는 인덱스 순서로 읽는다")
    void index() {
        assertThat(jdbc.queryForList("EXPLAIN SELECT * FROM tb_alert WHERE user_id = ? AND on_site = 1 ORDER BY id DESC LIMIT 30", me.getId()).getFirst())
                .containsEntry("key", "idx_alert_user_site")
                .extractingByKey("Extra").asString().doesNotContain("filesort");
    }
}
