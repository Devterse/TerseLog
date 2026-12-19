-- 게시판 목록의 카운터 정렬(좋아요순·댓글순·조회순, PostSortType.LIKES/COMMENT/HITS)용 복합 인덱스.
--   쿼리: board_id = ? ORDER BY {카운터} DESC, id DESC (PostRepositoryImpl.getList, 깊은 페이지는 지연 조인 ①의 id 고르기)
--   인덱스를 역방향으로 읽어 filesort 없이 페이지(LIMIT)만큼만 읽는다.
-- V2는 "카운터는 조회·좋아요·댓글마다 원자 UPDATE되므로 쓰기마다 인덱스 항목이 옮겨진다"는 이유로 이 인덱스를 두지 않았다.
--   그 결과 카운터 정렬은 게시판의 모든 행을 읽어 filesort했다(측정값은 docs/post.md "게시글 조회·목록").
--   전제 변경: view_cnt는 조회마다가 아니라 PostViewCountFlusher가 주기적으로 모아 UPDATE하므로 인덱스 갱신이 드물다.
-- 트레이드오프: like_cnt·comment_cnt는 좋아요·취소, 댓글 등록·삭제마다 원자 UPDATE되어 그때마다 보조 인덱스 항목이
--   옮겨진다(삭제 + 삽입). 이 갱신은 이미 잡은 게시글 행 락 안에서 일어나고 목록 조회는 잠그지 않으며 새 인덱스는 유니크가
--   아니므로 새 락 대기·데드락 경로는 없다. 비용은 UPDATE당 보조 인덱스 쓰기와 락 보유 시간이 조금 느는 것이고(쓰기 처리량
--   측정값은 docs/post.md), 인덱스 3개만큼 tb_post 쓰기(등록·삭제·게시판 이동)와 저장 공간도 는다.
-- V1의 FK 단일 인덱스 idx_post_board는 선두 컬럼이 겹치지만 DROP하지 않는다(V2 주석과 같은 이유).

-- 좋아요순: board_id = ? ORDER BY like_cnt DESC, id DESC
CREATE INDEX IF NOT EXISTS idx_post_board_like_cnt ON tb_post (board_id, like_cnt, id);

-- 댓글순: board_id = ? ORDER BY comment_cnt DESC, id DESC
CREATE INDEX IF NOT EXISTS idx_post_board_comment_cnt ON tb_post (board_id, comment_cnt, id);

-- 조회순: board_id = ? ORDER BY view_cnt DESC, id DESC
CREATE INDEX IF NOT EXISTS idx_post_board_view_cnt ON tb_post (board_id, view_cnt, id);
