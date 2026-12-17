-- 이메일 인증 여부. 인증하지 않은 회원은 로그인할 수 없다(app.email-verification.required).
-- 이 마이그레이션 전에 가입한 회원은 인증한 것으로 채운다(로그인이 막히지 않게). 이후 새 행의 기본값은 0(미인증)이다
--   (애플리케이션은 항상 값을 넣지만, 직접 넣은 행이 인증된 것으로 시작하지 않게).
ALTER TABLE tb_user ADD COLUMN email_verified BIT(1) NOT NULL DEFAULT 1;
ALTER TABLE tb_user ALTER COLUMN email_verified SET DEFAULT 0;
