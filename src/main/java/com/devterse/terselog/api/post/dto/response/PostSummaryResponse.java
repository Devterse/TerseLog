package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 게시글 목록용 응답. 본문 전체(최대 10,000자) 대신 앞부분 미리보기만 담아 목록 응답 크기를 줄인다.
 * 본문 전체는 게시글 조회(PostResponse)에서 내려준다.
 */
@Getter
public class PostSummaryResponse {

    public static final int PREVIEW_LENGTH = 100;   // 미리보기 최대 글자 수(코드 포인트 기준)
    // 목록 쿼리가 DB에서 읽는 본문 앞부분 길이(문자 수). 공백 압축 후에도 PREVIEW_LENGTH가 남도록 여유를 둔다.
    // 앞부분에 공백·줄바꿈이 이보다 길게 몰려 있으면 미리보기가 PREVIEW_LENGTH보다 짧아질 수 있다
    public static final int CONTENT_HEAD_LENGTH = PREVIEW_LENGTH * 3;

    private final Long id;
    private final String title;
    private final String preview;
    private final int viewCnt;
    private final int commentCnt;
    private final int likeCnt;
    private final BoardResponse board;
    private final AuthorResponse user;
    private final LocalDateTime createAt;
    private final LocalDateTime updateAt;

    // 엔티티 한 건 변환용(목록 조회는 QueryDSL 프로젝션을 쓴다). 지금은 테스트에서 미리보기 기준값을 만들 때 쓴다
    public PostSummaryResponse(Post post) {
        this(post.getId(), post.getTitle(), post.getContent(), post.getViewCnt(), post.getCommentCnt(), post.getLikeCnt(),
                post.getBoard(), post.getUser(), post.getCreateAt(), post.getUpdateAt());
    }

    /**
     * 목록 쿼리(PostRepositoryImpl) 프로젝션용. contentHead는 본문 전체가 아니라 DB에서 자른 앞부분(CONTENT_HEAD_LENGTH자)이다
     */
    @QueryProjection
    public PostSummaryResponse(Long id, String title, String contentHead, int viewCnt, int commentCnt, int likeCnt,
                               Board board, User user, LocalDateTime createAt, LocalDateTime updateAt) {
        this.id = id;
        this.title = title;
        this.preview = preview(contentHead);
        this.viewCnt = viewCnt;
        this.commentCnt = commentCnt;
        this.likeCnt = likeCnt;
        this.board = BoardResponse.of(board);
        this.user = AuthorResponse.of(user);
        this.createAt = createAt;
        this.updateAt = updateAt;
    }

    public static PostSummaryResponse of(Post post) {
        return new PostSummaryResponse(post);
    }

    // 줄바꿈·연속 공백을 한 칸으로 줄이고 앞부분만 자른다. 이모지 등이 반으로 잘리지 않도록 코드 포인트 단위로 자른다
    static String preview(String content) {
        String text = content.replaceAll("\\s+", " ").strip();
        if (text.codePointCount(0, text.length()) <= PREVIEW_LENGTH) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, PREVIEW_LENGTH));
    }
}
