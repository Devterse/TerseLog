package com.devterse.terselog.api.board.service;

import com.devterse.terselog.api.board.dto.request.BoardCreate;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class BoardServiceImpl implements BoardService {

    private final BoardRepository boardRepository;
    private final PostRepository postRepository;

    @Override
    @Transactional(readOnly = true)
    public List<BoardResponse> findAll() {
        return boardRepository.findAll(Sort.by("id")).stream().map(BoardResponse::new).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public BoardResponse get(Long boardId) {
        Board board = boardRepository.findById(boardId).orElseThrow(BoardException::notFound);
        return BoardResponse.of(board);
    }

    @Override
    @Transactional
    public Long save(BoardCreate boardCreate) {
        if (boardRepository.existsByName(boardCreate.getName())) {
            throw BoardException.duplicate();
        }
        return boardRepository.save(boardCreate.toEntity()).getId();
    }

    @Override
    @Transactional
    public void edit(Long boardId, BoardEdit boardEdit) {
        Board board = boardRepository.findById(boardId).orElseThrow(BoardException::notFound);

        if (boardRepository.existsByNameAndIdNot(boardEdit.getName(), boardId)) {
            throw BoardException.duplicate();
        }

        board.edit(boardEdit.getName(), boardEdit.getDescription(), boardEdit.getWritePermission());
    }

    @Override
    @Transactional
    public void delete(Long boardId) {
        Board board = boardRepository.findById(boardId).orElseThrow(BoardException::notFound);

        if (postRepository.existsByBoardId(boardId)) {
            throw BoardException.hasPosts();
        }

        boardRepository.delete(board);
    }
}
