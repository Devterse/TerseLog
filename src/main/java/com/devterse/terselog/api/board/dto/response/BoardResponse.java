package com.devterse.terselog.api.board.dto.response;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import lombok.Getter;

@Getter
public class BoardResponse {

    private final Long id;
    private final String name;
    private final String description;
    private final BoardWritePermission writePermission;    // 클라이언트가 글쓰기 버튼 노출을 정할 때 쓴다

    public BoardResponse(Board board) {
        this(board.getId(), board.getName(), board.getDescription(), board.getWritePermission());
    }

    // 엔티티 없이 컬럼만 읽는 프로젝션용(PostSummaryResponse, PostResponse)
    public BoardResponse(Long id, String name, String description, BoardWritePermission writePermission) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.writePermission = writePermission;
    }

    public static BoardResponse of(Board board) {
        return new BoardResponse(board);
    }

}
