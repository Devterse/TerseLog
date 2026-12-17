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
 * 미리보기는 마크다운 기호를 걷어낸 일반 텍스트다(MarkdownPlainText). 프론트는 {@code {{ }}}로 출력한다(v-html 금지).
 */
@Getter
public class PostSummaryResponse {

    public static final int PREVIEW_LENGTH = 100;   // 미리보기 최대 글자 수(코드 포인트 기준)
    // 목록 쿼리가 DB에서 읽는 본문 앞부분 길이(문자 수). 마크다운 기호·이미지 주소·코드 블록을 걷어낸 뒤에도
    // PREVIEW_LENGTH가 남도록 여유를 둔다(한 페이지 최대 100행 × 1,000자). 앞부분이 코드 블록·이미지로만 채워져 있으면
    // 미리보기가 PREVIEW_LENGTH보다 짧거나 비어 있을 수 있다
    public static final int CONTENT_HEAD_LENGTH = PREVIEW_LENGTH * 10;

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

    // 엔티티 한 건 변환용(목록 조회는 QueryDSL 프로젝션을 쓴다). 지금은 테스트에서 미리보기 기준값을 만들 때 쓴다
    public PostSummaryResponse(Post post) {
        this.id = post.getId();
        this.title = post.getTitle();
        this.preview = preview(post.getContent());
        this.viewCnt = post.getViewCnt();
        this.commentCnt = post.getCommentCnt();
        this.likeCnt = post.getLikeCnt();
        this.board = BoardResponse.of(post.getBoard());
        this.user = AuthorResponse.of(post.getUser());
        this.createAt = UtcTime.toInstant(post.getCreateAt());
        this.updateAt = UtcTime.toInstant(post.getUpdateAt());
    }

    /**
     * 목록 쿼리(PostRepositoryImpl) 프로젝션용. contentHead는 본문 전체가 아니라 DB에서 자른 앞부분(CONTENT_HEAD_LENGTH자)이다.
     * 게시판·작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다(작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public PostSummaryResponse(Long id, String title, String contentHead, int viewCnt, int commentCnt, int likeCnt,
                               Long boardId, String boardName, String boardDescription, BoardWritePermission boardWritePermission,
                               Long userId, String userNickname, boolean userDeleted,
                               LocalDateTime createAt, LocalDateTime updateAt) {
        this.id = id;
        this.title = title;
        this.preview = preview(contentHead);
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

    // 마크다운 기호를 걷어내고, 줄바꿈·연속 공백을 한 칸으로 줄여 앞부분만 자른다.
    // 이모지 등이 반으로 잘리지 않도록 코드 포인트 단위로 자른다
    static String preview(String content) {
        String text = MarkdownPlainText.toPlainText(content).replaceAll("\\s+", " ").strip();
        if (text.codePointCount(0, text.length()) <= PREVIEW_LENGTH) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, PREVIEW_LENGTH));
    }
}
