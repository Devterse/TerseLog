-- 2026-12 댓글 소프트 삭제 스키마 변경 (MariaDB)
-- 운영(prod)은 spring.jpa.hibernate.ddl-auto=validate 이므로 새 버전을 배포하기 전에 실행한다.
-- IF NOT EXISTS(MariaDB 문법)로 여러 번 실행해도 안전하다.
--
-- Comment.deleted (@ColumnDefault("false") + nullable=false)
--   대댓글이 남아 있는 부모 댓글을 삭제하면 행을 지우지 않고 deleted=1로 표시한다.
--   기존 행은 DEFAULT 0(삭제 안 됨)으로 채워진다. 없으면 신버전이 validate에서 "missing column [deleted]"로 기동 실패한다.
--   구버전은 이 컬럼을 모르지만 DEFAULT 0이 있어 INSERT가 실패하지 않으므로, 배포 전에 실행해도 된다.
ALTER TABLE tb_comment ADD COLUMN IF NOT EXISTS deleted BIT(1) NOT NULL DEFAULT 0;
