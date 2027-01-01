-- 알림을 일정에서 분리한다(docs/alert.md). 일정 전용이던 tb_notification을 어떤 알림이든 담는 tb_alert로 바꾼다.
-- lead_time(일정의 알림 시점) 대신 문구(content)와 누르면 열 경로(link)를 담고, 날짜와 관계없는 알림을 위해 event_date는 비울 수 있다.
-- type에 상수를 추가하면 ENUM 목록도 새 V{n}에서 MODIFY한다
RENAME TABLE tb_notification TO tb_alert, tb_notification_setting TO tb_alert_setting;

ALTER TABLE tb_alert
    ADD COLUMN type    ENUM ('SCHEDULE') NOT NULL DEFAULT 'SCHEDULE' AFTER user_id,
    ADD COLUMN content VARCHAR(200) NOT NULL DEFAULT '' AFTER title,
    ADD COLUMN link    VARCHAR(200) NOT NULL DEFAULT '' AFTER content,
    MODIFY event_date DATE NULL;

UPDATE tb_alert
SET link    = CONCAT('/schedule?date=', event_date),
    content = CASE lead_time
                  WHEN 'DAY_OF' THEN '오늘 일정이에요'
                  WHEN 'TEN_MINUTES' THEN '10분 뒤에 시작해요'
                  WHEN 'ONE_HOUR' THEN '1시간 뒤에 시작해요'
                  ELSE '하루 전이에요'
        END;

ALTER TABLE tb_alert
    DROP COLUMN lead_time,
    ALTER COLUMN type DROP DEFAULT,
    ALTER COLUMN content DROP DEFAULT,
    ALTER COLUMN link DROP DEFAULT,
    RENAME INDEX idx_notification_user_site TO idx_alert_user_site,
    RENAME INDEX idx_notification_created TO idx_alert_created;

-- 제약 이름도 새 표 이름에 맞춘다
ALTER TABLE tb_alert DROP FOREIGN KEY fk_notification_user;
ALTER TABLE tb_alert ADD CONSTRAINT fk_alert_user FOREIGN KEY (user_id) REFERENCES tb_user (id);
ALTER TABLE tb_alert_setting DROP FOREIGN KEY fk_notification_setting_user;
ALTER TABLE tb_alert_setting ADD CONSTRAINT fk_alert_setting_user FOREIGN KEY (user_id) REFERENCES tb_user (id);
