-- 2026-12 리팩터링 스키마 변경 (MariaDB)
-- 운영(prod)은 spring.jpa.hibernate.ddl-auto=validate 이므로 아래 단계를 수동으로, 순서대로 실행한다.
-- IF EXISTS / IF NOT EXISTS(MariaDB 문법)로 여러 번 실행해도 안전하다.
-- 기준: 현재 엔티티 vs 로컬 DB(test) information_schema, MariaDB 11.7
--
-- 순서: [1단계] 배포 전 → [2단계] 새 버전 배포 → [3단계] 배포 후(구버전 인스턴스가 모두 내려간 뒤)
--   tb_comment.password를 배포 전에 DROP하면 아직 떠 있는 구버전의 댓글 INSERT(password 포함)가 실패한다.
--   NOT NULL 그대로 배포하면 신버전의 댓글 INSERT(password 없음)가 실패한다.
--   그래서 배포 전에는 NULL 허용으로만 바꾸고, 구버전이 모두 내려간 뒤에 DROP한다.


-- =====================================================================
-- [1단계] 배포 전: 구버전·신버전이 모두 동작하는 상태로 만든다
-- =====================================================================

-- 1-1. 토큰 버전 추가 (User.tokenVersion, @ColumnDefault("0") + nullable=false)
--      기존 행은 DEFAULT 0으로 채워진다. 없으면 신버전이 validate에서 "missing column [token_version]"으로 기동 실패한다.
--      구버전은 이 컬럼을 모르지만 DEFAULT 0이 있어 INSERT가 실패하지 않는다.
ALTER TABLE tb_user ADD COLUMN IF NOT EXISTS token_version INT NOT NULL DEFAULT 0;

-- 1-1b. 낙관적 락 버전 추가 (User.version, @Version + @ColumnDefault("0") + nullable=false, Java Long)
--      회원 수정과 비밀번호 변경이 동시에 커밋될 때 서로 덮어쓰지 않게 한다(충돌 시 409).
--      구버전은 이 컬럼을 모르지만 DEFAULT 0이 있어 INSERT가 실패하지 않는다.
--      MariaDB 11.6+는 innodb_snapshot_isolation=ON이 기본이라 충돌이 에러 1020으로 나고,
--      GlobalExceptionHandler가 이를 409로 매핑한다. 운영 DB의 버전·설정이 다르면 낙관적 락 예외(409)로 처리된다.
ALTER TABLE tb_user ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 1-2. 댓글 비밀번호를 NULL 허용으로 변경 (Comment.password 필드 삭제 준비)
--      구버전은 계속 값을 넣고, 신버전은 컬럼을 빼고 INSERT해도 실패하지 않는다.
--      실행 전 현재 타입을 확인하고 길이를 그대로 맞춘다(아래는 varchar(255) 기준).
--      MODIFY는 컬럼에 따로 지정된 CHARACTER SET/COLLATE를 테이블 기본값으로 바꾼다. 실행 전 Collation을 확인하고,
--      테이블 기본값과 다르면 아래 ALTER에 CHARACTER SET .. COLLATE ..를 함께 지정한다(3단계에서 DROP할 컬럼이라 영향은 작다).
-- SHOW FULL COLUMNS FROM tb_comment LIKE 'password';
-- SHOW TABLE STATUS LIKE 'tb_comment';   -- Collation 열이 테이블 기본값
-- SELECT column_type, is_nullable
--   FROM information_schema.columns
--  WHERE table_schema = DATABASE() AND table_name = 'tb_comment' AND column_name = 'password';
ALTER TABLE tb_comment MODIFY COLUMN IF EXISTS password VARCHAR(255) NULL;

-- 1-3. 컬럼 길이 명시 (Post.title, Board.name/description, User.username/email: length = 255)
--      Hibernate 기본값(255)과 같아 기존 varchar(255) 컬럼은 변경할 필요가 없다. 아래 조회로 확인만 한다.
-- SELECT table_name, column_name, column_type
--   FROM information_schema.columns
--  WHERE table_schema = DATABASE()
--    AND (table_name, column_name) IN (('tb_post','title'), ('tb_board','name'), ('tb_board','description'),
--                                      ('tb_user','username'), ('tb_user','email'));

-- 1-4. 게시판 이름 unique (Board @Table(uniqueConstraints = @UniqueConstraint(name = "uk_board_name", columnNames = "name")))
--      신버전은 validate만 하므로 인덱스가 없어도 기동은 되지만, 중복 이름을 DB에서 막으려면 추가한다.
--      구버전도 등록·수정 시 같은 이름 중복을 사전 검사하므로 배포 전에 추가해도 동작이 바뀌지 않는다.
-- 사전 확인: 0행이어야 한다. 행이 나오면 이름을 정리한 뒤 실행한다.
-- SELECT name, COUNT(*) AS c FROM tb_board GROUP BY name HAVING c > 1;
ALTER TABLE tb_board ADD UNIQUE INDEX IF NOT EXISTS uk_board_name (name);

-- 1-5. Role.MANAGER 제거 (실행 SQL 없음, 확인만)
--      신버전 Role enum에 MANAGER가 없어 user_roles에 'MANAGER' 행이 있으면 해당 회원 조회 시 enum 변환에 실패한다.
--      사전 확인: 0이어야 한다. 0이 아니면 해당 행을 USER 또는 ADMIN으로 정리한 뒤 배포한다.
-- SELECT COUNT(*) FROM user_roles WHERE roles = 'MANAGER';
--      roles 컬럼이 ENUM 타입이면 정의에서 'MANAGER'를 빼는 변경은 선택 사항이다(남아 있어도 신버전 동작에 영향 없음).

-- 참고: 역방향 @OneToMany(Board.posts, User.posts/comments, Post.comments, ChatRoom.members/messages) 제거는
--       매핑만 바뀌어 스키마 변경이 없다.


-- =====================================================================
-- [2단계] 새 버전 배포
-- =====================================================================
--   (SQL 없음) 신버전을 배포하고, 구버전 인스턴스가 모두 내려갔는지 확인한다.
--   롤백이 필요하면 이 시점까지는 구버전으로 되돌릴 수 있다(password 컬럼이 남아 있음).


-- =====================================================================
-- [3단계] 배포 후: 구버전이 모두 내려가고 롤백 가능성이 없을 때 실행한다
-- =====================================================================

-- 3-1. 댓글 비밀번호 컬럼 삭제
--      엔티티에 없는 컬럼은 validate에서 오류가 나지 않으므로 신버전 동작에는 영향이 없다.
--      이 단계 이후에는 구버전으로 롤백할 수 없다.
ALTER TABLE tb_comment DROP COLUMN IF EXISTS password;
