-- V1 기준 스키마 (MariaDB). 2026-12 기준 엔티티 전체.
-- Flyway 도입 전 수동 마이그레이션(docs/db-migration-*.sql, 삭제됨 — git 이력 c6c5d6b에 있음)이 만든 최종 상태를 포함한다.
-- 컬럼 타입은 Hibernate가 ddl-auto=validate에서 받아들이는 타입(Hibernate가 생성하는 타입)과 같다. 제약·인덱스 이름은 읽기 쉽게 붙였다.
-- 이미 테이블이 있던 DB는 spring.flyway.baseline-on-migrate로 이 파일을 건너뛰고 V1 기준점만 기록한다.
--   그런 DB는 위 수동 마이그레이션을 모두 적용한 상태여야 한다. validate는 빠진 테이블·컬럼만 잡고,
--   빠진 유니크 제약, NULL 허용 여부, 남아 있는 옛 컬럼(tb_comment.password 등)은 잡지 못하므로 직접 확인한다.
--   또 그런 DB는 제약·인덱스 이름이 Hibernate 자동 이름이라 V1과 다르다(V2에서 이름으로 DROP하면 실패). 데이터가 필요 없으면 DB를 새로 만들어 V1부터 적용한다.
-- 이후 스키마 변경은 이 파일을 고치지 말고 V2__설명.sql부터 새 파일로 추가한다(적용된 파일을 고치면 체크섬 검증에 실패한다).
-- ENUM 컬럼(@Enumerated(STRING))에 상수를 추가하면 ALTER TABLE ... MODIFY 마이그레이션도 함께 추가한다.

CREATE TABLE tb_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    create_at     DATETIME(6)  NULL,
    update_at     DATETIME(6)  NULL,
    username      VARCHAR(255) NOT NULL,
    email         VARCHAR(255) NOT NULL,
    nickname      VARCHAR(20)  NOT NULL,
    password      VARCHAR(255) NOT NULL,
    deleted       BIT(1)       NOT NULL DEFAULT 0,
    token_version INT          NOT NULL DEFAULT 0,
    version       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_username UNIQUE (username),
    CONSTRAINT uk_user_email UNIQUE (email),
    CONSTRAINT uk_user_nickname UNIQUE (nickname)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE user_roles (
    user_id BIGINT                NOT NULL,
    roles   ENUM ('USER','ADMIN') NULL,
    CONSTRAINT uk_user_roles_user_role UNIQUE (user_id, roles),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_board (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    create_at   DATETIME(6)  NULL,
    update_at   DATETIME(6)  NULL,
    name        VARCHAR(255) NULL,
    description VARCHAR(255) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_board_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_post (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    create_at   DATETIME(6)  NULL,
    update_at   DATETIME(6)  NULL,
    title       VARCHAR(255) NOT NULL,
    content     TEXT         NOT NULL,
    like_cnt    INT          NOT NULL,
    view_cnt    INT          NOT NULL,
    comment_cnt INT          NOT NULL,
    board_id    BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_post_board (board_id),
    KEY idx_post_user (user_id),
    CONSTRAINT fk_post_board FOREIGN KEY (board_id) REFERENCES tb_board (id),
    CONSTRAINT fk_post_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_comment (
    id        BIGINT      NOT NULL AUTO_INCREMENT,
    create_at DATETIME(6) NULL,
    update_at DATETIME(6) NULL,
    content   TEXT        NOT NULL,
    post_id   BIGINT      NOT NULL,
    parent_id BIGINT      NULL,
    user_id   BIGINT      NOT NULL,
    deleted   BIT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_comment_post (post_id),
    KEY idx_comment_parent (parent_id),
    KEY idx_comment_user (user_id),
    CONSTRAINT fk_comment_post FOREIGN KEY (post_id) REFERENCES tb_post (id),
    CONSTRAINT fk_comment_parent FOREIGN KEY (parent_id) REFERENCES tb_comment (id),
    CONSTRAINT fk_comment_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 유니크 인덱스가 post_id로 시작하므로 post_id 단독 인덱스는 두지 않는다
CREATE TABLE tb_post_like (
    id        BIGINT      NOT NULL AUTO_INCREMENT,
    create_at DATETIME(6) NULL,
    update_at DATETIME(6) NULL,
    post_id   BIGINT      NOT NULL,
    user_id   BIGINT      NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_post_like_post_user UNIQUE (post_id, user_id),
    KEY idx_post_like_user (user_id),
    CONSTRAINT fk_post_like_post FOREIGN KEY (post_id) REFERENCES tb_post (id),
    CONSTRAINT fk_post_like_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_chat_room (
    id        BIGINT                  NOT NULL AUTO_INCREMENT,
    create_at DATETIME(6)             NULL,
    update_at DATETIME(6)             NULL,
    type      ENUM ('DIRECT','GROUP') NOT NULL,
    name      VARCHAR(255)            NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_chat_member (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    create_at    DATETIME(6) NULL,
    update_at    DATETIME(6) NULL,
    chat_room_id BIGINT      NULL,
    user_id      BIGINT      NULL,
    is_active    BIT(1)      NOT NULL,
    joined_at    DATETIME(6) NULL,
    left_at      DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_chat_member_room (chat_room_id),
    KEY idx_chat_member_user (user_id),
    CONSTRAINT fk_chat_member_room FOREIGN KEY (chat_room_id) REFERENCES tb_chat_room (id),
    CONSTRAINT fk_chat_member_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE tb_chat_message (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    create_at    DATETIME(6)  NULL,
    update_at    DATETIME(6)  NULL,
    message_uuid VARCHAR(255) NOT NULL,
    chat_room_id BIGINT       NOT NULL,
    sender_id    BIGINT       NOT NULL,
    content      TEXT         NOT NULL,
    type         ENUM ('ENTER','TALK','IMAGE','FILE','SYSTEM','LEAVE','TYPING') NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_chat_message_uuid UNIQUE (message_uuid),
    KEY idx_chat_message_room (chat_room_id),
    KEY idx_chat_message_sender (sender_id),
    CONSTRAINT fk_chat_message_room FOREIGN KEY (chat_room_id) REFERENCES tb_chat_room (id),
    CONSTRAINT fk_chat_message_sender FOREIGN KEY (sender_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
