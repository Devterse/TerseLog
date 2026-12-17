-- 업로드한 이미지 기록. 이미지 삭제 API(본인·ADMIN)와 글에 쓰이지 않는 이미지 정리 작업(ImageOrphanCleaner)이 쓴다.
-- user_id는 업로더다. image 도메인은 user를 모르므로(계층표) 엔티티는 연관관계 없이 id만 갖고, 무결성은 FK로 지킨다
--   (회원은 지우지 않고 탈퇴 처리하므로 FK가 탈퇴를 막지 않는다).
-- 정리 작업은 id 순서(PK)로 create_at < 기준 시각인 행을 읽으므로 별도 인덱스를 두지 않는다.
-- 이 마이그레이션 전에 올린 파일은 기록이 없어 삭제 API·정리 작업 대상이 아니다.
CREATE TABLE tb_image (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    create_at   DATETIME(6)  NULL,
    update_at   DATETIME(6)  NULL,
    stored_name VARCHAR(64)  NOT NULL,
    user_id     BIGINT       NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_image_stored_name UNIQUE (stored_name),
    CONSTRAINT fk_image_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
