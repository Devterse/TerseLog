package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.dto.response.AuthorResponse;
import lombok.Getter;

import java.time.Instant;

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

    public static PostResponse of(Post post) {
        return new PostResponse(post, false);
    }

    public static PostResponse of(Post post, boolean liked) {
        return new PostResponse(post, liked);
    }
}
