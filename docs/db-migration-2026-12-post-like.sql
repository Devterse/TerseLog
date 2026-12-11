-- 2026-12 게시글 좋아요 스키마 변경 (MariaDB)
-- 운영(prod)은 spring.jpa.hibernate.ddl-auto=validate 이므로 새 버전을 배포하기 전에 실행한다.
-- IF NOT EXISTS로 여러 번 실행해도 안전하다. 새 테이블만 추가하므로 구버전 실행 중에 적용해도 된다.
--
-- PostLike (tb_post_like)
--   회원이 누른 게시글 좋아요. (post_id, user_id) 유니크 제약으로 한 회원은 한 글에 한 번만 누를 수 있다.
--   좋아요 수는 기존 tb_post.like_cnt 컬럼에 원자 UPDATE로 반영한다(컬럼 추가 없음).
--   유니크 인덱스가 post_id로 시작하므로 post_id 단독 인덱스는 따로 만들지 않는다.
CREATE TABLE IF NOT EXISTS tb_post_like (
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
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
