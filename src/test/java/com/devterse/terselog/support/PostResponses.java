package com.devterse.terselog.support;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.entity.User;

/** 게시글 엔티티로 응답을 만드는 테스트 도우미. 실제 조회 쿼리의 프로젝션과 같은 생성자를 쓴다 */
public final class PostResponses {

    private PostResponses() {
    }

    public static PostResponse detail(Post post) {
        Board board = post.getBoard();
        User user = post.getUser();
        return new PostResponse(post.getId(), post.getTitle(), post.getContent(), post.getVisibility(), post.getViewCnt(), post.getCommentCnt(),
                board.getId(), board.getName(), board.getDescription(), board.getWritePermission(), board.getIcon(),
                user.getId(), user.getNickname(), user.isDeleted(), post.getCreateAt(), post.getUpdateAt());
    }

    public static PostSummaryResponse summary(Post post) {
        Board board = post.getBoard();
        User user = post.getUser();
        return new PostSummaryResponse(post.getId(), post.getTitle(), post.getPreview(), post.getVisibility(), post.getViewCnt(), post.getCommentCnt(),
                board.getId(), board.getName(), board.getDescription(), board.getWritePermission(), board.getIcon(),
                user.getId(), user.getNickname(), user.isDeleted(), post.getCreateAt(), post.getUpdateAt());
    }
}
