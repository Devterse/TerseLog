package com.devterse.terselog.api.board.entity;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BoardWritePermissionTest {

    @Test
    @DisplayName("글쓰기 권한을 주지 않고 만든 게시판은 MEMBER(로그인 회원 누구나)다")
    void defaultIsMember() {
        // when
        Board board = Board.builder().name("b").description("d").build();

        // then
        assertThat(board.getWritePermission()).isEqualTo(BoardWritePermission.MEMBER);
        assertThat(board.canWrite(false)).isTrue();
        assertThat(board.canWrite(true)).isTrue();
    }

    @Test
    @DisplayName("ADMIN 게시판은 관리자만 쓸 수 있다")
    void adminOnly() {
        // when
        Board board = Board.builder().name("b").description("d").writePermission(BoardWritePermission.ADMIN).build();

        // then
        assertThat(board.canWrite(false)).isFalse();
        assertThat(board.canWrite(true)).isTrue();
    }
}
