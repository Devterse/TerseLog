package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.post.entity.Post;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 게시글 목록용 응답. 본문 전체(최대 10,000자) 대신 앞부분 미리보기만 담아 목록 응답 크기를 줄인다.
 * 본문 전체는 게시글 조회(PostResponse)에서 내려준다.
 */
@Getter
public class PostSummaryResponse {

    public static final int PREVIEW_LENGTH = 100;   // 미리보기 최대 글자 수(코드 포인트 기준)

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

    public PostSummaryResponse(Post post) {
        this.id = post.getId();
        this.title = post.getTitle();
        this.preview = preview(post.getContent());
        this.viewCnt = post.getViewCnt();
        this.commentCnt = post.getCommentCnt();
        this.likeCnt = post.getLikeCnt();
        this.board = BoardResponse.of(post.getBoard());
        this.user = AuthorResponse.of(post.getUser());
        this.createAt = post.getCreateAt();
        this.updateAt = post.getUpdateAt();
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
