package com.devterse.terselog.api.schedule.entity;

import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

/** 보낸 일정 알림. 제목·날짜는 보낼 때의 값을 복사한 것이라 일정을 고치거나 지워도 바뀌지 않는다 */
@Getter
@Entity
@Table(name = "tb_notification")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = Schedule.TITLE_MAX_LENGTH)
    private String title;
    @Column(nullable = false)
    private LocalDate eventDate;
    private LocalTime eventTime;
    @Enumerated(EnumType.STRING)
    @Column(name = "lead_time", nullable = false)
    private ReminderLead lead;

    @Column(name = "is_read", nullable = false)
    private boolean read;
    // 사이트 목록에 보일지. false면 이메일로만 보낸 것이다
    @Column(nullable = false)
    private boolean onSite;
    @Column(nullable = false)
    private boolean emailed;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Builder
    public Notification(Schedule schedule, LocalDate eventDate, ReminderLead lead, boolean onSite, boolean emailed) {
        this.user = schedule.getUser();
        this.title = schedule.getTitle();
        this.eventDate = eventDate;
        this.eventTime = schedule.getStartTime();
        this.lead = lead;
        this.onSite = onSite;
        this.emailed = emailed;
    }
}
