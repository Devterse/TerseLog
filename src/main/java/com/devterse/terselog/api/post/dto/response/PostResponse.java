package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.dto.response.AuthorResponse;
import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDateTime;

@Getter
public class PostResponse {

    private final Long id;
    private final String title;
    private final String content;
    private final int viewCnt;
    private final int commentCnt;
    private final BoardResponse board;
    private final AuthorResponse user;
    private final Instant createAt;
    private final Instant updateAt;

    // 엔티티 한 건 변환용(게시글 조회는 QueryDSL 프로젝션을 쓴다). 외부에서는 of(Post)로 만든다(of(Post)는 지금 테스트에서만 쓴다)
    private PostResponse(Post post) {
        this.id = post.getId();
        this.title = post.getTitle();
        this.content = post.getContent();
        this.viewCnt = post.getViewCnt();
        this.commentCnt = post.getCommentCnt();
        this.board = BoardResponse.of(post.getBoard());
        this.user = AuthorResponse.of(post.getUser());
        this.createAt = UtcTime.toInstant(post.getCreateAt());
        this.updateAt = UtcTime.toInstant(post.getUpdateAt());
    }

    /**
     * 게시글 조회 쿼리(PostRepositoryImpl.findDetailById) 프로젝션용. 게시판·작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다
     * (작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public PostResponse(Long id, String title, String content, int viewCnt, int commentCnt,
                        Long boardId, String boardName, String boardDescription, BoardWritePermission boardWritePermission,
                        Long userId, String userNickname, boolean userDeleted,
                        LocalDateTime createAt, LocalDateTime updateAt) {
        this(id, title, content, viewCnt, commentCnt,
                BoardResponse.of(boardId, boardName, boardDescription, boardWritePermission),
                AuthorResponse.of(userId, userNickname, userDeleted),
                UtcTime.toInstant(createAt), UtcTime.toInstant(updateAt));
    }

    private PostResponse(Long id, String title, String content, int viewCnt, int commentCnt,
                         BoardResponse board, AuthorResponse user, Instant createAt, Instant updateAt) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.viewCnt = viewCnt;
        this.commentCnt = commentCnt;
        this.board = board;
        this.user = user;
        this.createAt = createAt;
        this.updateAt = updateAt;
    }

    public static PostResponse of(Post post) {
        return new PostResponse(post);
    }

    /** viewCnt만 바꾼 사본(DB 값에 아직 반영되지 않은 Redis 증가분을 더할 때) */
    public PostResponse withViewCnt(int viewCnt) {
        return new PostResponse(id, title, content, viewCnt, commentCnt, board, user, createAt, updateAt);
    }
}
