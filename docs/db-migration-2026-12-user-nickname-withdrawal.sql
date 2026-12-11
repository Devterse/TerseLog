-- 2026-12 닉네임·회원 탈퇴(익명화) 스키마 변경 (MariaDB)
-- 운영(prod)은 spring.jpa.hibernate.ddl-auto=validate 이므로 아래 단계를 수동으로, 순서대로 실행한다.
-- IF EXISTS / IF NOT EXISTS(MariaDB 문법)로 여러 번 실행해도 안전하다.
-- 로컬(ddl-auto=update)도 기존 회원이 있으면 이 파일을 먼저 실행한다. 그렇지 않으면 빈 닉네임이 겹쳐 유니크 인덱스를 만들지 못한다.
--
-- 순서: [1단계] 배포 전 → [2단계] 새 버전 배포 → [3단계] 배포 후(구버전 인스턴스가 모두 내려간 뒤)
--   nickname을 배포 전에 NOT NULL로 바꾸면 아직 떠 있는 구버전의 회원가입(nickname 없음)이 실패한다.
--   그래서 배포 전에는 NULL 허용 컬럼으로 추가해 기존 회원만 채우고, 구버전이 모두 내려간 뒤에 NOT NULL로 바꾼다.
--   신버전의 validate는 컬럼 존재와 타입만 확인하므로 NULL 허용 상태에서도 기동한다.


-- =====================================================================
-- [1단계] 배포 전
-- =====================================================================

-- 1-1. 닉네임 (User.nickname, 공개 응답의 작성자 이름)
--      기존 회원은 로그인 아이디를 드러내지 않도록 'user{id}'로 채운다. 회원이 로그인 후 회원 정보 수정으로 바꾼다.
ALTER TABLE tb_user ADD COLUMN IF NOT EXISTS nickname VARCHAR(20) NULL;
UPDATE tb_user SET nickname = CONCAT('user', id) WHERE nickname IS NULL;
ALTER TABLE tb_user ADD UNIQUE INDEX IF NOT EXISTS uk_user_nickname (nickname);

-- 1-2. 탈퇴 여부 (User.deleted, @ColumnDefault("false") + nullable=false)
--      기존 행은 DEFAULT 0(탈퇴 안 함)으로 채워진다. 구버전은 이 컬럼을 몰라도 DEFAULT가 있어 INSERT가 실패하지 않는다.
ALTER TABLE tb_user ADD COLUMN IF NOT EXISTS deleted BIT(1) NOT NULL DEFAULT 0;


-- =====================================================================
-- [2단계] 새 버전 배포
-- =====================================================================
--   (SQL 없음) 신버전을 배포하고, 구버전 인스턴스가 모두 내려갔는지 확인한다.
--   참고: 신버전은 회원 탈퇴 시 행을 지우지 않고 익명화한다(아이디·이메일·닉네임 → 'deleted-{id}').


-- =====================================================================
-- [3단계] 배포 후: 구버전이 모두 내려간 뒤 실행한다
-- =====================================================================

-- 3-1. 배포 사이에 구버전으로 가입한 회원의 닉네임을 채우고 NOT NULL로 바꾼다
UPDATE tb_user SET nickname = CONCAT('user', id) WHERE nickname IS NULL;
ALTER TABLE tb_user MODIFY COLUMN nickname VARCHAR(20) NOT NULL;
