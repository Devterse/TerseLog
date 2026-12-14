-- 게시판별 글쓰기 권한(BoardWritePermission). 기존 게시판은 지금처럼 로그인 회원 누구나 쓸 수 있게 MEMBER로 채운다.
-- 상수를 추가하면 이 ENUM 목록도 새 V{n}에서 MODIFY한다(Hibernate validate는 ENUM 값 목록을 비교하지 않는다)
ALTER TABLE tb_board
    ADD COLUMN write_permission ENUM('MEMBER', 'ADMIN') NOT NULL DEFAULT 'MEMBER';
