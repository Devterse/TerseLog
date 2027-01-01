-- 일정과 알림(docs/schedule.md). start_date·start_time은 사용자가 고른 한국 날짜·시각 그대로이고(UTC가 아니다), start_time이 NULL이면 종일이다.
-- next_remind_at은 다음에 알림을 보낼 UTC 시각이다. 알림을 고르지 않았거나 더 보낼 것이 없으면 NULL이다. 알림 작업이 1분마다 이 컬럼으로 찾는다.
-- 달력은 한 회원의 것을 날짜로 읽는다: (user_id, start_date).
-- 상수를 추가하면 ENUM 목록도 새 V{n}에서 MODIFY한다(Hibernate validate는 ENUM 값 목록을 비교하지 않는다)
CREATE TABLE tb_schedule (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    create_at      DATETIME(6)   NULL,
    update_at      DATETIME(6)   NULL,
    user_id        BIGINT        NOT NULL,
    title          VARCHAR(100)  NOT NULL,
    memo           VARCHAR(1000) NOT NULL,
    start_date     DATE          NOT NULL,
    start_time     TIME          NULL,
    repeat_type    ENUM ('DAILY','MONTHLY','NONE','WEEKLY','YEARLY') NOT NULL,
    next_remind_at DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_schedule_user_date (user_id, start_date),
    KEY idx_schedule_next_remind (next_remind_at),
    CONSTRAINT fk_schedule_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 고른 알림 시점(여러 개). 일정을 지우면 함께 지운다
CREATE TABLE tb_schedule_reminder (
    schedule_id BIGINT NOT NULL,
    lead_time   ENUM ('DAY_OF','ONE_DAY','ONE_HOUR','TEN_MINUTES') NOT NULL,
    PRIMARY KEY (schedule_id, lead_time),
    CONSTRAINT fk_schedule_reminder_schedule FOREIGN KEY (schedule_id) REFERENCES tb_schedule (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 보낸 알림. 보낼 때의 제목·날짜를 복사해 두어 일정을 고치거나 지워도 그대로 남는다. 오래된 것은 NotificationCleaner가 지운다.
-- on_site가 false면 이메일로만 보낸 것이라 목록에 나오지 않고 하루 메일 수를 세는 데만 쓴다.
CREATE TABLE tb_notification (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    create_at  DATETIME(6)  NULL,
    update_at  DATETIME(6)  NULL,
    user_id    BIGINT       NOT NULL,
    title      VARCHAR(100) NOT NULL,
    event_date DATE         NOT NULL,
    event_time TIME         NULL,
    lead_time  ENUM ('DAY_OF','ONE_DAY','ONE_HOUR','TEN_MINUTES') NOT NULL,
    is_read    BIT(1)       NOT NULL,
    on_site    BIT(1)       NOT NULL,
    emailed    BIT(1)       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_notification_user_site (user_id, on_site, id),
    KEY idx_notification_created (create_at),
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 알림을 어디로 받을지. 바꾼 적이 없는 회원은 행이 없고 둘 다 켜진 것으로 본다
CREATE TABLE tb_notification_setting (
    user_id BIGINT NOT NULL,
    site    BIT(1) NOT NULL,
    email   BIT(1) NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_notification_setting_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
