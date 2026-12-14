package com.devterse.terselog.api.board.constants;

/**
 * 게시판에 글을 쓸 수 있는 최소 역할. 게시판을 만들 때 관리자가 고른다.
 * 값 이름은 회원 역할(user의 Role)과 맞추되, board가 user를 모르도록 board의 enum으로 둔다(CLAUDE.md 계층표).
 * 관리자 여부는 호출하는 쪽이 SecurityUtil.isAdmin()으로 넘긴다.
 * 상수를 추가하면 tb_board.write_permission ENUM 목록도 Flyway로 함께 바꾼다.
 */
public enum BoardWritePermission {

    USER,       // USER 이상: 로그인한 회원 누구나(관리자 포함)
    ADMIN;      // ADMIN 이상: 관리자만(공지 등)

    public static final BoardWritePermission DEFAULT = USER;

    public boolean allows(boolean admin) {
        return this == USER || admin;
    }
}
