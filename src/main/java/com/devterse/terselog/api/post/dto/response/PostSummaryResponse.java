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

/**
 * 게시글 목록용 응답. 본문 전체(최대 10,000자) 대신 앞부분 미리보기만 담아 목록 응답 크기를 줄인다.
 * 본문 전체(마크다운 원문)는 게시글 조회(PostResponse)에서 내려준다.
 * 미리보기는 마크다운 기호를 걷어낸 일반 텍스트로, 글 등록·수정 때 계산해 저장한 {@code tb_post.preview}를 그대로 담는다(PostPreview).
 * 프론트는 {@code {{ }}}로 출력한다(v-html 금지).
 */
@Getter
public class PostSummaryResponse {

    private final Long id;
    private final String title;
    private final String preview;
    private final int viewCnt;
    private final int commentCnt;
    private final int likeCnt;
    private final BoardResponse board;
    private final AuthorResponse user;
    private final Instant createAt;
    private final Instant updateAt;

    // 엔티티 한 건 변환용(목록 조회는 QueryDSL 프로젝션을 쓴다). 지금은 테스트에서만 쓴다
    public PostSummaryResponse(Post post) {
        this.id = post.getId();
        this.title = post.getTitle();
        this.preview = post.getPreview();
        this.viewCnt = post.getViewCnt();
        this.commentCnt = post.getCommentCnt();
        this.likeCnt = post.getLikeCnt();
        this.board = BoardResponse.of(post.getBoard());
        this.user = AuthorResponse.of(post.getUser());
        this.createAt = UtcTime.toInstant(post.getCreateAt());
        this.updateAt = UtcTime.toInstant(post.getUpdateAt());
    }

    /**
     * 목록 쿼리(PostRepositoryImpl) 프로젝션용. preview는 저장된 미리보기 컬럼 값이다(본문은 읽지 않는다).
     * 게시판·작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다(작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public PostSummaryResponse(Long id, String title, String preview, int viewCnt, int commentCnt, int likeCnt,
                               Long boardId, String boardName, String boardDescription, BoardWritePermission boardWritePermission,
                               Long userId, String userNickname, boolean userDeleted,
                               LocalDateTime createAt, LocalDateTime updateAt) {
        this.id = id;
        this.title = title;
        this.preview = preview;
        this.viewCnt = viewCnt;
        this.commentCnt = commentCnt;
        this.likeCnt = likeCnt;
        this.board = new BoardResponse(boardId, boardName, boardDescription, boardWritePermission);
        this.user = AuthorResponse.of(userId, userNickname, userDeleted);
        this.createAt = UtcTime.toInstant(createAt);
        this.updateAt = UtcTime.toInstant(updateAt);
    }

    public static PostSummaryResponse of(Post post) {
        return new PostSummaryResponse(post);
    }
}
