-- 임시저장한 글(쓰는 중인 새 글). 게시하면 글을 등록하는 트랜잭션에서 지운다. 쓴 사람만 볼 수 있다.
-- board_id는 고르지 않았으면 NULL이다. 게시판을 지우면 남의 임시저장이 삭제를 막지 않게 NULL로 바꾼다(ON DELETE SET NULL).
-- 목록은 한 회원의 것을 최근에 저장한 순서로 읽는다: (user_id, update_at, id). FK의 user_id 인덱스도 겸한다.
CREATE TABLE tb_post_draft (
    id        BIGINT       NOT NULL AUTO_INCREMENT,
    create_at DATETIME(6)  NULL,
    update_at DATETIME(6)  NULL,
    title     VARCHAR(255) NOT NULL,
    content   TEXT         NOT NULL,
    preview   VARCHAR(100) NOT NULL,
    board_id  BIGINT       NULL,
    user_id   BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_post_draft_user_updated (user_id, update_at, id),
    KEY idx_post_draft_board (board_id),
    CONSTRAINT fk_post_draft_board FOREIGN KEY (board_id) REFERENCES tb_board (id) ON DELETE SET NULL,
    CONSTRAINT fk_post_draft_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
