package com.devterse.terselog.api.post.entity;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

@Getter
@Entity
@Table(name = "tb_post")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Post extends BaseEntity {

    public static final int TITLE_MAX_LENGTH = 255;
    // TEXT(65,535바이트) 컬럼. utf8mb4 최악 4바이트 기준 16,383자 이하로 둔다
    public static final int CONTENT_MAX_LENGTH = 10000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = TITLE_MAX_LENGTH)
    private String title;
    //    @Lob
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    private int likeCnt;
    private int viewCnt;
    private int commentCnt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "board_id", nullable = false)
    private Board board;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Builder
    public Post(String title, String content, Board board, User user) {
        this.title = title;
        this.content = content;
        this.board = board;
        this.user = user;
    }

    //post 수정 메서드
    public void edit(PostEdit postEdit, Board board) {
        this.title = postEdit.getTitle();
        this.content = postEdit.getContent();
        this.board = board;
    }
}
