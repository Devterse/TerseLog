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
    private final int likeCnt;
    private final boolean liked;    // 로그인 사용자가 좋아요를 눌렀는지. 비로그인은 false
    private final BoardResponse board;
    private final AuthorResponse user;
    private final Instant createAt;
    private final Instant updateAt;

    // 엔티티 한 건 변환용(게시글 조회는 QueryDSL 프로젝션을 쓴다). 지금은 테스트에서 쓴다
    public PostResponse(Post post, boolean liked) {
        this.id = post.getId();
        this.title = post.getTitle();
        this.content = post.getContent();
        this.viewCnt = post.getViewCnt();
        this.commentCnt = post.getCommentCnt();
        this.likeCnt = post.getLikeCnt();
        this.liked = liked;
        this.board = BoardResponse.of(post.getBoard());
        this.user = AuthorResponse.of(post.getUser());
        this.createAt = UtcTime.toInstant(post.getCreateAt());
        this.updateAt = UtcTime.toInstant(post.getUpdateAt());
    }

    /**
     * 게시글 조회 쿼리(PostRepositoryImpl.findDetailById) 프로젝션용. liked는 쿼리에서 정하지 않으므로 false로 만들고
     * 서비스가 {@link #withLiked(boolean)}로 채운다. 게시판·작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다
     * (작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public PostResponse(Long id, String title, String content, int viewCnt, int commentCnt, int likeCnt,
                        Long boardId, String boardName, String boardDescription, BoardWritePermission boardWritePermission,
                        Long userId, String userNickname, boolean userDeleted,
                        LocalDateTime createAt, LocalDateTime updateAt) {
        this(id, title, content, viewCnt, commentCnt, likeCnt, false,
                new BoardResponse(boardId, boardName, boardDescription, boardWritePermission),
                AuthorResponse.of(userId, userNickname, userDeleted),
                UtcTime.toInstant(createAt), UtcTime.toInstant(updateAt));
    }

    private PostResponse(Long id, String title, String content, int viewCnt, int commentCnt, int likeCnt, boolean liked,
                         BoardResponse board, AuthorResponse user, Instant createAt, Instant updateAt) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.viewCnt = viewCnt;
        this.commentCnt = commentCnt;
        this.likeCnt = likeCnt;
        this.liked = liked;
        this.board = board;
        this.user = user;
        this.createAt = createAt;
        this.updateAt = updateAt;
    }

    public static PostResponse of(Post post) {
        return new PostResponse(post, false);
    }

    public static PostResponse of(Post post, boolean liked) {
        return new PostResponse(post, liked);
    }

    /** liked만 바꾼 사본 */
    public PostResponse withLiked(boolean liked) {
        return new PostResponse(id, title, content, viewCnt, commentCnt, likeCnt, liked, board, user, createAt, updateAt);
    }

    /** viewCnt만 바꾼 사본(DB 값에 아직 반영되지 않은 Redis 증가분을 더할 때) */
    public PostResponse withViewCnt(int viewCnt) {
        return new PostResponse(id, title, content, viewCnt, commentCnt, likeCnt, liked, board, user, createAt, updateAt);
    }
}
