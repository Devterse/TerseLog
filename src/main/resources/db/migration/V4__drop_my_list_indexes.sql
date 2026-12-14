-- 내 글·내 댓글 목록(GET /api/v1/users/me/posts, /comments) 삭제로 그 전용 인덱스(V2)를 지운다.
-- 두 인덱스는 V2가 고정 이름으로 만든 것이라 이름으로 지워도 된다.
-- user_id FK가 쓸 인덱스(V1의 idx_post_user·idx_comment_user)는 남긴다.
-- Flyway 도입 전 DB(baseline-on-migrate)는 FK 인덱스 이름이 V1과 달라, V2 인덱스를 만들 때 암묵 FK 인덱스가
--   대체됐다면 user_id 인덱스가 V2 인덱스뿐일 수 있다. 이때 DROP이 FK 오류(1553)로 실패하지 않도록
--   user_id 단일 인덱스를 먼저 보장한다(V1로 만든 DB는 이미 있어 건너뛴다).
CREATE INDEX IF NOT EXISTS idx_post_user ON tb_post (user_id);
CREATE INDEX IF NOT EXISTS idx_comment_user ON tb_comment (user_id);

DROP INDEX IF EXISTS idx_post_user_created ON tb_post;
DROP INDEX IF EXISTS idx_comment_user_deleted_created ON tb_comment;
