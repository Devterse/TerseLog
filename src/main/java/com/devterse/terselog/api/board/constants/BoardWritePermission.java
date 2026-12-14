package com.devterse.terselog.api.board.constants;

/**
 * 게시판에 글을 쓸 수 있는 사람. 게시판을 만들 때 관리자가 고른다.
 * user의 Role을 쓰지 않고 board가 자기 정책으로 둔다(board는 common만 의존, CLAUDE.md 계층표).
 * 관리자 여부는 호출하는 쪽이 SecurityUtil.isAdmin()으로 넘긴다.
 * 상수를 추가하면 tb_board.write_permission ENUM 목록도 Flyway로 함께 바꾼다.
 */
public enum BoardWritePermission {

    MEMBER,     // 로그인한 회원 누구나
    ADMIN;      // 관리자만(공지 등)

    public static final BoardWritePermission DEFAULT = MEMBER;

    public boolean allows(boolean admin) {
        return this == MEMBER || admin;
    }
}
