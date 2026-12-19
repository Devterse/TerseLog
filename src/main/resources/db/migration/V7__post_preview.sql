-- 게시글 목록 미리보기(마크다운 기호를 걷어낸 본문 앞부분, 최대 100자). 글 등록·수정 때 애플리케이션(PostPreview)이 계산해 넣는다.
-- 목록 요청마다 본문에 정규식을 돌리던 비용을 쓰기 시점으로 옮긴다. utf8mb4 VARCHAR 길이는 문자(코드 포인트) 수다.
-- 기존 행은 빈 문자열로 시작하고 V8__backfill_post_preview(Java 마이그레이션)가 채운다.
ALTER TABLE tb_post ADD COLUMN preview VARCHAR(100) NOT NULL DEFAULT '';
