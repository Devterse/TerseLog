package com.devterse.terselog.api.board.entity;

import com.devterse.terselog.api.board.dto.request.BoardEdit;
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

    //board 수정 메서드
    public void edit(BoardEdit boardEdit) {
        this.name = boardEdit.getName();
        this.description = boardEdit.getDescription();
    }

}
