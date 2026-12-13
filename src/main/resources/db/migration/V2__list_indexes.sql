-- 목록 조회용 복합 인덱스. WHERE의 등치 컬럼 → ORDER BY 컬럼 순서로 두어, 페이지(LIMIT)만큼만 인덱스 순서대로 읽고
-- filesort(조건에 맞는 행 전체를 읽어 정렬) 하지 않게 한다. 정렬의 마지막 id는 같은 시각의 순서를 고정하는 기준이다.
-- V1의 FK 단일 인덱스(idx_post_board 등)는 아래 인덱스의 선두 컬럼과 겹치지만 DROP하지 않는다
--   (baseline-on-migrate로 받은 Flyway 도입 전 DB는 인덱스 이름이 V1과 달라 이름으로 DROP하면 실패한다).
-- 좋아요순·댓글순·조회순 정렬(PostSortType.GREAT/COMMENT/HITS)용 인덱스는 두지 않는다: 카운터는 조회·좋아요·댓글마다
--   원자 UPDATE되므로 인덱스를 두면 쓰기마다 인덱스 항목이 옮겨진다. 게시판 단위 filesort로 감당하고 필요해지면 다시 검토한다.

-- 게시판 목록 기본 정렬(최근순): board_id = ? ORDER BY create_at DESC, id DESC (PostRepositoryImpl.getList, PostSortType.RECENT)
CREATE INDEX IF NOT EXISTS idx_post_board_created ON tb_post (board_id, create_at, id);

-- 내 글: user_id = ? ORDER BY create_at DESC, id DESC (PostRepositoryImpl.findByUserId)
CREATE INDEX IF NOT EXISTS idx_post_user_created ON tb_post (user_id, create_at, id);

-- 댓글 목록(부모 댓글): post_id = ? AND parent_id IS NULL ORDER BY create_at DESC, id DESC (CommentRepositoryImpl.findParentComments)
-- 선두 post_id로 게시글 삭제의 벌크 DELETE(post_id = ?)도 쓸 수 있다.
CREATE INDEX IF NOT EXISTS idx_comment_post_parent_created ON tb_comment (post_id, parent_id, create_at, id);

-- 대댓글 목록: parent_id = ? ORDER BY create_at, id (CommentRepositoryImpl.findRepliesByParentId)
-- 대댓글 수(countRepliesByParentIds의 parent_id IN … GROUP BY)·existsByParentId는 선두 parent_id로 쓴다.
CREATE INDEX IF NOT EXISTS idx_comment_parent_created ON tb_comment (parent_id, create_at, id);

-- 내 댓글: user_id = ? AND deleted = false ORDER BY create_at DESC, id DESC (CommentRepositoryImpl.findByUserId)
-- count 쿼리(user_id = ? AND deleted = false)도 이 인덱스만 읽고 끝난다.
CREATE INDEX IF NOT EXISTS idx_comment_user_deleted_created ON tb_comment (user_id, deleted, create_at, id);
