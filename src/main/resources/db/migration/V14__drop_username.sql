-- 로그인 아이디 제거(2026-12-26 사용자 결정: 이메일로 로그인). 로그인·중복 확인은 이메일(uk_user_email)로 한다.
-- 기존 회원은 가입한 이메일과 쓰던 비밀번호로 로그인한다. 지운 아이디는 되돌릴 수 없다.
-- 컬럼 하나짜리 유니크 인덱스(uk_user_username)는 컬럼을 지울 때 함께 지워진다(MariaDB 11.4에서 확인.
-- Flyway 도입 전 DB처럼 인덱스 이름이 달라도 같으므로 이름으로 DROP하지 않는다).
ALTER TABLE tb_user DROP COLUMN username;
