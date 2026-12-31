package com.devterse.terselog.api.board.dto.request;

import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.text.TextUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class BoardEdit {

    @NotBlank(message = "게시판명을 입력해주세요.")
    @Size(max = Board.NAME_MAX_LENGTH, message = "게시판명은 {max}자 이하로 입력해주세요.")
    private final String name;

    @NotBlank(message = "설명을 입력해주세요.")
    @Size(max = Board.DESCRIPTION_MAX_LENGTH, message = "설명은 {max}자 이하로 입력해주세요.")
    private final String description;

    // 빠뜨리면 기본값으로 바뀌어 공지 게시판이 모두에게 열리지 않도록 수정에서는 필수다
    @NotNull(message = "글쓰기 권한을 선택해주세요.")
    private final BoardWritePermission writePermission;

    // 메뉴에 보이는 아이콘. 나중에 추가한 필드라 필수로 만들면 이전 화면의 수정이 깨진다. 생략하면 지금 아이콘을 그대로 둔다
    private final BoardIcon icon;

    @Builder
    public BoardEdit(String name, String description, BoardWritePermission writePermission, BoardIcon icon) {
        // 앞뒤 공백만 다른 이름(" 공지"·"공지")이 따로 만들어지지 않게 검증·중복 확인 전에 공백을 지운다
        this.name = TextUtil.strip(name);
        this.description = TextUtil.strip(description);
        this.writePermission = writePermission;
        this.icon = icon;
    }
}
