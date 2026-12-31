package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.post.constants.PostVisibility;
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
    private final PostVisibility visibility;
    private final int viewCnt;
    private final int commentCnt;
    private final BoardResponse board;
    private final AuthorResponse user;
    private final Instant createAt;
    private final Instant updateAt;

    /**
     * 게시글 조회 쿼리(PostRepositoryImpl.findDetailById) 프로젝션용. 게시판·작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다
     * (작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public PostResponse(Long id, String title, String content, PostVisibility visibility, int viewCnt, int commentCnt,
                        Long boardId, String boardName, String boardDescription, BoardWritePermission boardWritePermission,
                        BoardIcon boardIcon,
                        Long userId, String userNickname, boolean userDeleted,
                        LocalDateTime createAt, LocalDateTime updateAt) {
        this(id, title, content, visibility, viewCnt, commentCnt,
                BoardResponse.of(boardId, boardName, boardDescription, boardWritePermission, boardIcon),
                AuthorResponse.of(userId, userNickname, userDeleted),
                UtcTime.toInstant(createAt), UtcTime.toInstant(updateAt));
    }

    private PostResponse(Long id, String title, String content, PostVisibility visibility, int viewCnt, int commentCnt,
                         BoardResponse board, AuthorResponse user, Instant createAt, Instant updateAt) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.visibility = visibility;
        this.viewCnt = viewCnt;
        this.commentCnt = commentCnt;
        this.board = board;
        this.user = user;
        this.createAt = createAt;
        this.updateAt = updateAt;
    }

    /** viewCnt만 바꾼 사본(DB에서 읽은 뒤 이번 조회를 더할 때) */
    public PostResponse withViewCnt(int viewCnt) {
        return new PostResponse(id, title, content, visibility, viewCnt, commentCnt, board, user, createAt, updateAt);
    }
}
