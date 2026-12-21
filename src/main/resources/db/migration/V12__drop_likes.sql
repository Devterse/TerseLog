-- 좋아요 기능 제거(2026-12-20 사용자 결정: 블로그에 필요 없는 기능). 조회수(view_cnt)·댓글 수(comment_cnt)와 그 정렬은 유지한다.
--   지우는 것: tb_post_like 테이블, tb_post.like_cnt 컬럼, V10의 좋아요순 정렬 인덱스.
-- 순서: 좋아요 테이블 → 좋아요순 정렬 인덱스 → 컬럼.
--   MariaDB는 컬럼을 DROP해도 그 컬럼을 포함한 복합 인덱스를 지우지 않고 남은 컬럼으로 줄여 남긴다
--   (예: (board_id, like_cnt, id) → (board_id, id)). 쓸모없는 인덱스가 남지 않게 V10의 인덱스를 먼저 지운다.
--   tb_post.board_id FK는 idx_post_board_created(board_id, create_at, id) 등 다른 복합 인덱스가 계속 덮는다.
-- IF EXISTS: baseline-on-migrate로 받은 Flyway 도입 전 DB는 인덱스 이름이 다를 수 있다(남아도 위 이유로 줄어든 인덱스일 뿐 동작에는 영향 없음).

DROP TABLE IF EXISTS tb_post_like;

DROP INDEX IF EXISTS idx_post_board_like_cnt ON tb_post;

ALTER TABLE tb_post DROP COLUMN IF EXISTS like_cnt;
