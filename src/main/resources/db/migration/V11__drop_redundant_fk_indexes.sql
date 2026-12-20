-- V1의 FK 단일 인덱스 중 같은 컬럼으로 시작하는 복합 인덱스(V2·V10)가 있는 것을 지운다.
--   InnoDB FK는 참조 컬럼이 선두인 인덱스만 있으면 되므로 DROP 뒤에는 복합 인덱스를 쓴다(FK는 그대로 유지된다).
--   단일 인덱스를 남기면 행 INSERT·DELETE와 FK 컬럼 변경마다 쓸데없는 보조 인덱스 쓰기와 저장 공간만 든다.
-- 덮는 복합 인덱스가 없는 FK 단일 인덱스는 남긴다(FK가 쓴다): tb_post.idx_post_user, tb_comment.idx_comment_user,
--   tb_post_like.idx_post_like_user, tb_image의 user_id 인덱스. tb_post_like.post_id·user_roles.user_id는 유니크 제약이 덮는다.
-- IF EXISTS: baseline-on-migrate로 받은 Flyway 도입 전 DB는 FK 인덱스 이름이 V1과 달라 이 문장이 건너뛰어질 수 있다
--   (그 인덱스는 남지만 동작에는 영향이 없다). 같은 이름이 있으면 덮는 V2·V10 인덱스도 있으므로 FK 오류(1553) 없이 지워진다.
-- 덮는 복합 인덱스를 나중에 지우면 FK가 쓸 인덱스가 없어지므로, 그때는 단일 인덱스를 먼저 만든다(V4와 같은 방식).

-- tb_post.board_id: idx_post_board_created(board_id, create_at, id), V10의 idx_post_board_{like,comment,view}_cnt가 덮는다
DROP INDEX IF EXISTS idx_post_board ON tb_post;

-- tb_comment.post_id: idx_comment_post_parent_created(post_id, parent_id, create_at, id)가 덮는다
DROP INDEX IF EXISTS idx_comment_post ON tb_comment;

-- tb_comment.parent_id: idx_comment_parent_created(parent_id, create_at, id)가 덮는다
DROP INDEX IF EXISTS idx_comment_parent ON tb_comment;
