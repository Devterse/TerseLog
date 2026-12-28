package com.devterse.terselog.api.post.entity;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.post.preview.PostPreview;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 임시저장한 글(쓰는 중인 새 글). 제목·본문은 빈 문자열일 수 있고 게시판은 아직 고르지 않았으면 null이다 */
@Getter
@Entity
@Table(name = "tb_post_draft")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PostDraft extends BaseEntity {

    public static final int MAX_PER_USER = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = Post.TITLE_MAX_LENGTH)
    private String title;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;
    // 목록 미리보기. Post와 같이 항상 content에서 계산한다
    @Column(nullable = false, length = PostPreview.MAX_LENGTH)
    private String preview;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "board_id")
    private Board board;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Builder
    public PostDraft(String title, String content, Board board, User user) {
        this.user = user;
        edit(title, content, board);
    }

    public void edit(String title, String content, Board board) {
        this.title = title;
        this.content = content;
        this.preview = PostPreview.from(content);
        this.board = board;
    }
}
