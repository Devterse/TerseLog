package com.devterse.terselog.api.board.dto.response;

import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import lombok.Getter;

@Getter
public class BoardResponse {

    private final Long id;
    private final String name;
    private final String description;
    private final BoardWritePermission writePermission;    // 클라이언트가 글쓰기 버튼 노출을 정할 때 쓴다
    private final BoardIcon icon;    // 메뉴에서 이름 앞에 보인다

    private BoardResponse(Long id, String name, String description, BoardWritePermission writePermission, BoardIcon icon) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.writePermission = writePermission;
        this.icon = icon;
    }

    public static BoardResponse of(Board board) {
        return new BoardResponse(board.getId(), board.getName(), board.getDescription(), board.getWritePermission(),
                board.getIcon());
    }

    // 엔티티 없이 컬럼만 읽는 프로젝션용(PostSummaryResponse, PostResponse)
    public static BoardResponse of(Long id, String name, String description, BoardWritePermission writePermission, BoardIcon icon) {
        return new BoardResponse(id, name, description, writePermission, icon);
    }

}
