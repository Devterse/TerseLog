package com.devterse.terselog.api.alert.entity;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

/** 보낸 알림. 보낼 때의 내용을 복사한 것이라 원본(일정 등)을 고치거나 지워도 바뀌지 않는다 */
@Getter
@Entity
@Table(name = "tb_alert")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Alert extends BaseEntity {

    public static final int TITLE_MAX_LENGTH = 100;
    public static final int CONTENT_MAX_LENGTH = 200;
    public static final int LINK_MAX_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertType type;
    @Column(nullable = false, length = TITLE_MAX_LENGTH)
    private String title;
    @Column(nullable = false, length = CONTENT_MAX_LENGTH)
    private String content;
    // 누르면 열 화면의 경로(/로 시작)
    @Column(nullable = false, length = LINK_MAX_LENGTH)
    private String link;
    // 알리는 일이 있는 날짜·시각(한국 시간). 날짜와 관계없는 알림이면 둘 다 null, 시각만 null이면 종일이다
    private LocalDate eventDate;
    private LocalTime eventTime;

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
    public Alert(User user, AlertType type, String title, String content, String link,
                 LocalDate eventDate, LocalTime eventTime, boolean onSite, boolean emailed) {
        this.user = user;
        this.type = type;
        this.title = title;
        this.content = content;
        this.link = link;
        this.eventDate = eventDate;
        this.eventTime = eventTime;
        this.onSite = onSite;
        this.emailed = emailed;
    }
}
