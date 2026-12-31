package com.devterse.terselog.api.post.entity;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.preview.PostPreview;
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
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;
    // 목록 미리보기. 항상 content에서 계산한 값이다(content를 바꾸는 생성자·edit()가 함께 계산한다, PostPreview)
    @Column(nullable = false, length = PostPreview.MAX_LENGTH)
    private String preview;

    private int viewCnt;
    private int commentCnt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "board_id", nullable = false)
    private Board board;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // 값을 주지 않으면 모두에게 공개한다
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PostVisibility visibility;

    @Builder
    public Post(String title, String content, Board board, User user, PostVisibility visibility) {
        this.title = title;
        this.content = content;
        this.preview = PostPreview.from(content);
        this.board = board;
        this.user = user;
        this.visibility = visibility == null ? PostVisibility.DEFAULT : visibility;
    }

    // 게시글 수정. 엔티티는 요청 DTO를 모르고 값만 받는다
    public void edit(String title, String content, Board board) {
        this.title = title;
        this.content = content;
        this.preview = PostPreview.from(content);
        this.board = board;
    }

    public void changeVisibility(PostVisibility visibility) {
        this.visibility = visibility;
    }

    /** 이 회원이 볼 수 있는 글인지. 조회 쿼리의 같은 조건은 PostRepositoryImpl.visibleTo */
    public boolean isVisibleTo(Long viewerId) {
        return visibility == PostVisibility.PUBLIC || user.getId().equals(viewerId);
    }
}
