package com.devterse.terselog.api.post.entity;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.post.constants.PostVisibility;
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

    // 게시할 때 쓸 공개 범위. 이어 쓸 때 "나만 보기"를 고른 것을 잊고 공개하지 않게 함께 저장한다
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PostVisibility visibility = PostVisibility.DEFAULT;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "board_id")
    private Board board;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Builder
    public PostDraft(String title, String content, Board board, User user, PostVisibility visibility) {
        this.user = user;
        edit(title, content, board, visibility);
    }

    /** visibility가 null이면(보내지 않는 옛 클라이언트) 지금 값을 유지한다 */
    public void edit(String title, String content, Board board, PostVisibility visibility) {
        this.title = title;
        this.content = content;
        this.preview = PostPreview.from(content);
        this.board = board;
        if (visibility != null) {
            this.visibility = visibility;
        }
    }
}
