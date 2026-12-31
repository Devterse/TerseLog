-- 공개 범위(PostVisibility): 모두에게 공개 / 나만 보기. 기존 글과 임시저장은 지금처럼 모두에게 공개로 채운다.
-- 상수를 추가하면 이 ENUM 목록도 새 V{n}에서 MODIFY한다(Hibernate validate는 ENUM 값 목록을 비교하지 않는다)
ALTER TABLE tb_post
    ADD COLUMN visibility ENUM('PUBLIC', 'PRIVATE') NOT NULL DEFAULT 'PUBLIC';

ALTER TABLE tb_post_draft
    ADD COLUMN visibility ENUM('PUBLIC', 'PRIVATE') NOT NULL DEFAULT 'PUBLIC';

-- 게시판 목록은 이제 "공개 글이거나 내 글"만 고른다: board_id = ? AND (visibility = 'PUBLIC' OR user_id = ?).
-- 두 컬럼을 목록 인덱스 끝에 붙여, 깊은 페이지의 id 고르기와 전체 개수 세기가 지금처럼 인덱스만 읽고 끝나게 한다
-- (없으면 건너뛰는 행마다 본문이 든 행을 읽는다). 정렬 순서(정렬 기준, id)는 그대로다.
-- 한 문장으로 지우고 만든다: tb_post.board_id FK가 쓸 인덱스가 중간에 없어지지 않는다.
ALTER TABLE tb_post
    DROP INDEX IF EXISTS idx_post_board_created,
    DROP INDEX IF EXISTS idx_post_board_comment_cnt,
    DROP INDEX IF EXISTS idx_post_board_view_cnt,
    ADD INDEX idx_post_board_created (board_id, create_at, id, visibility, user_id),
    ADD INDEX idx_post_board_comment_cnt (board_id, comment_cnt, id, visibility, user_id),
    ADD INDEX idx_post_board_view_cnt (board_id, view_cnt, id, visibility, user_id);
