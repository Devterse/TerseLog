package com.devterse.terselog.api.board.dto.request;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;

@Getter
public class BoardCreate {

    @NotBlank(message = "이름을 입력해주세요.")
    @Size(max = Board.NAME_MAX_LENGTH, message = "게시판명은 {max}자 이하로 입력해주세요.")
    private final String name;

    @NotBlank(message = "설명을 입력해주세요.")
    @Size(max = Board.DESCRIPTION_MAX_LENGTH, message = "설명은 {max}자 이하로 입력해주세요.")
    private final String description;

    // 글쓰기 권한(USER: USER 이상: 로그인 회원 누구나, ADMIN: 관리자만). 생략하면 USER
    private final BoardWritePermission writePermission;

    @Builder
    public BoardCreate(String name, String description, BoardWritePermission writePermission) {
        // 앞뒤 공백만 다른 이름(" 공지"·"공지")이 따로 만들어지지 않게 검증·중복 확인 전에 공백을 지운다
        this.name = strip(name);
        this.description = strip(description);
        this.writePermission = writePermission;
    }

    public Board toEntity() {
        return Board.builder()
                .name(name)
                .description(description)
                .writePermission(writePermission)
                .build();
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }
}
