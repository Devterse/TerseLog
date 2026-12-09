package com.devterse.terselog.api.board.service;

import com.devterse.terselog.api.board.dto.request.BoardCreate;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.board.dto.response.BoardResponse;

import java.util.List;

public interface BoardService {

    List<BoardResponse> findAll();
    BoardResponse get(Long boardId);
    BoardResponse save(BoardCreate boardCreate);
    BoardResponse edit(Long boardId, BoardEdit boardEdit);
    BoardResponse delete(Long boardId);
}
