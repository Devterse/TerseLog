package com.devterse.terselog.api.board.service;

import com.devterse.terselog.api.board.constants.BoardCode;
import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.springframework.data.domain.Sort;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BoardServiceTest {

    @Mock BoardRepository boardRepository;
    @Mock PostRepository postRepository;
    @InjectMocks BoardService boardService;

    Board board;

    @BeforeEach
    void setUp() {
        board = Board.builder().name("공지").description("d").build();
        ReflectionTestUtils.setField(board, "id", 10L);
    }

    @Test
    @DisplayName("게시글이 있으면 BOARD_HAS_POSTS이고 delete는 호출되지 않는다")
    void delete_hasPosts() {
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        given(postRepository.existsByBoardId(10L)).willReturn(true);

        assertThatThrownBy(() -> boardService.delete(10L))
                .isInstanceOfSatisfying(BoardException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(BoardCode.BOARD_HAS_POSTS));
        verify(boardRepository, never()).delete(any());
    }

    @Test
    @DisplayName("게시글이 없으면 게시판을 삭제한다")
    void delete_success() {
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        given(postRepository.existsByBoardId(10L)).willReturn(false);

        boardService.delete(10L);

        verify(boardRepository).delete(board);
    }

    @Test
    @DisplayName("없는 게시판이면 BOARD_NOT_FOUND이고 existsByBoardId는 호출되지 않는다")
    void delete_notFound() {
        given(boardRepository.findById(10L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> boardService.delete(10L))
                .isInstanceOfSatisfying(BoardException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(BoardCode.BOARD_NOT_FOUND));
        verify(postRepository, never()).existsByBoardId(any());
        verify(boardRepository, never()).delete(any());
    }

    @Test
    @DisplayName("findAll은 id 오름차순 Sort로 조회한다")
    void findAll_sortedById() {
        given(boardRepository.findAll(Sort.by("id"))).willReturn(List.of(board));

        var result = boardService.findAll();

        assertThat(result).hasSize(1);
        verify(boardRepository).findAll(Sort.by("id"));
    }

    @Test
    @DisplayName("게시판 수정은 이름·설명과 함께 글쓰기 권한도 바꾼다")
    void edit_changesWritePermission() {
        // given
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        given(boardRepository.existsByNameAndIdNot("공지", 10L)).willReturn(false);

        // when
        boardService.edit(10L, BoardEdit.builder().name("공지").description("d2")
                .writePermission(BoardWritePermission.ADMIN).build());

        // then
        assertThat(board.getDescription()).isEqualTo("d2");
        assertThat(board.getWritePermission()).isEqualTo(BoardWritePermission.ADMIN);
    }

    @Test
    @DisplayName("게시판 수정은 아이콘을 바꾸고, 아이콘을 생략하면 지금 아이콘을 그대로 둔다")
    void edit_icon() {
        // given
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        given(boardRepository.existsByNameAndIdNot("공지", 10L)).willReturn(false);

        // when
        boardService.edit(10L, BoardEdit.builder().name("공지").description("d")
                .writePermission(BoardWritePermission.USER).icon(BoardIcon.MEGAPHONE).build());
        boardService.edit(10L, BoardEdit.builder().name("공지").description("d2")
                .writePermission(BoardWritePermission.USER).build());

        // then
        assertThat(board.getDescription()).isEqualTo("d2");
        assertThat(board.getIcon()).isEqualTo(BoardIcon.MEGAPHONE);
    }
}
