package com.devterse.terselog.api.board.constants;

/**
 * 메뉴에서 게시판 이름 앞에 보이는 아이콘. 관리자가 고르고, 그림은 프론트가 이름에 맞춰 그린다.
 * 상수를 추가하면 tb_board.icon ENUM 목록도 Flyway로 함께 바꾼다.
 */
public enum BoardIcon {

    FOLDER, PENCIL, CODE, BOOK, SUN, MEGAPHONE, PLANE, DUMBBELL, CAMERA, MUSIC,
    FILM, FOOD, COFFEE, HEART, STAR, LEAF, PAW, GAME, PALETTE, LIGHTBULB,
    WALLET, SCHOOL, WORK, HOME, PEOPLE, CHAT, PLACE, BIKE, TROPHY, GIFT;

    public static final BoardIcon DEFAULT = FOLDER;
}
