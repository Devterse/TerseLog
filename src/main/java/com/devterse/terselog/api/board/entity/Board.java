package com.devterse.terselog.api.board.entity;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Getter
@Entity
@Table(name = "tb_board",
        uniqueConstraints = @UniqueConstraint(name = "uk_board_name", columnNames = "name"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Board extends BaseEntity {

    public static final int NAME_MAX_LENGTH = 255;
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 요청 DTO(BoardCreate·BoardEdit)가 이미 필수로 받고, DB도 NOT NULL로 막는다(V13)
    @Column(length = NAME_MAX_LENGTH, nullable = false)
    private String name;

    @Column(length = DESCRIPTION_MAX_LENGTH, nullable = false)
    private String description;

    // 글쓰기 권한. 값을 주지 않으면 로그인 회원 누구나 쓸 수 있다
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BoardWritePermission writePermission;

    @Builder
    public Board(String name, String description, BoardWritePermission writePermission) {
        this.name = name;
        this.description = description;
        this.writePermission = writePermission == null ? BoardWritePermission.DEFAULT : writePermission;
    }

    // 게시판 수정. 엔티티는 요청 DTO를 모르고 값만 받는다
    public void edit(String name, String description, BoardWritePermission writePermission) {
        this.name = name;
        this.description = description;
        this.writePermission = writePermission;
    }

    /** 이 게시판에 글을 쓸 수 있는지. 관리자 여부는 호출하는 쪽이 넘긴다(board는 인증 방식을 모른다) */
    public boolean canWrite(boolean admin) {
        return writePermission.allows(admin);
    }

}
