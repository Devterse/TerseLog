-- 게시판 이름·설명을 NOT NULL로 바꾼다. 요청 DTO(BoardCreate·BoardEdit)는 이미 둘 다 필수(@NotBlank)로 받으므로
-- DB도 같은 규칙으로 막는다(V1에서는 NULL 허용이었다).
-- 직접 넣은 행 등으로 NULL이 남아 있을 수 있어 먼저 채운다. 이름은 UNIQUE(uk_board_name)라 id로 구분되는 값을 넣는다.
-- MODIFY로 NOT NULL을 걸어도 uk_board_name은 유지된다(MariaDB에서 확인). 길이는 Board.NAME_MAX_LENGTH·DESCRIPTION_MAX_LENGTH(255)와 같다.
UPDATE tb_board SET name = CONCAT('board-', id) WHERE name IS NULL;
UPDATE tb_board SET description = '' WHERE description IS NULL;
ALTER TABLE tb_board
    MODIFY name VARCHAR(255) NOT NULL,
    MODIFY description VARCHAR(255) NOT NULL;
