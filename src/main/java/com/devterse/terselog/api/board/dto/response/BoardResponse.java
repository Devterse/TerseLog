package com.devterse.terselog.api.board.dto.response;

import com.devterse.terselog.api.board.entity.Board;
import lombok.Getter;

@Getter
public class BoardResponse {

    private final Long id;
    private final String name;
    private final String description;

    public BoardResponse(Board board) {
        this(board.getId(), board.getName(), board.getDescription());
    }

    // 엔티티 없이 컬럼만 읽는 목록 프로젝션용(PostSummaryResponse)
    public BoardResponse(Long id, String name, String description) {
        this.id = id;
        this.name = name;
        this.description = description;
    }

    public static BoardResponse of(Board board) {
        return new BoardResponse(board);
    }

}
