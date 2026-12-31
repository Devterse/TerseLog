-- 게시판 아이콘(BoardIcon). 기존 게시판은 기본값인 폴더로 채운다.
-- 상수를 추가하면 이 ENUM 목록도 새 V{n}에서 MODIFY한다(Hibernate validate는 ENUM 값 목록을 비교하지 않는다)
ALTER TABLE tb_board
    ADD COLUMN icon ENUM('FOLDER', 'PENCIL', 'CODE', 'BOOK', 'SUN', 'MEGAPHONE', 'PLANE', 'DUMBBELL', 'CAMERA', 'MUSIC',
                         'FILM', 'FOOD', 'COFFEE', 'HEART', 'STAR', 'LEAF', 'PAW', 'GAME', 'PALETTE', 'LIGHTBULB',
                         'WALLET', 'SCHOOL', 'WORK', 'HOME', 'PEOPLE', 'CHAT', 'PLACE', 'BIKE', 'TROPHY', 'GIFT')
        NOT NULL DEFAULT 'FOLDER';
