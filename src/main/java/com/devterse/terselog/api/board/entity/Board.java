package com.devterse.terselog.api.board.entity;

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

    @Column(length = NAME_MAX_LENGTH)
    private String name;

    @Column(length = DESCRIPTION_MAX_LENGTH)
    private String description;

    @Builder
    public Board(String name, String description) {
        this.name = name;
        this.description = description;
    }

    // 게시판 수정. 엔티티는 요청 DTO를 모르고 값만 받는다
    public void edit(String name, String description) {
        this.name = name;
        this.description = description;
    }

}
