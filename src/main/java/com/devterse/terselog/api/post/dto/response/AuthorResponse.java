package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.user.entity.User;
import lombok.Getter;

// 게시글·댓글 작성자 공개 정보. 비로그인 조회에도 노출되므로 email·roles는 넣지 않는다.
@Getter
public class AuthorResponse {

    private final Long id;
    private final String username;

    public AuthorResponse(User user) {
        this.id = user.getId();
        this.username = user.getUsername();
    }

    public static AuthorResponse of(User user) {
        return new AuthorResponse(user);
    }
}
