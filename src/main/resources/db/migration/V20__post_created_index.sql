-- 모든 게시판의 글을 최근순으로 읽는 목록(GET /api/v1/posts)용.
-- 게시판 목록 인덱스는 board_id로 시작해 이 순서로 읽지 못한다(없으면 글 전체를 읽고 정렬한다).
-- 끝의 두 컬럼은 "공개 글이거나 내 글" 조건을 인덱스만 읽고 거르기 위한 것이다(V17과 같은 이유)
CREATE INDEX IF NOT EXISTS idx_post_created ON tb_post (create_at, id, visibility, user_id);
