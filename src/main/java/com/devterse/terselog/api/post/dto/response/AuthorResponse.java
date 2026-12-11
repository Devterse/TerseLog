package com.devterse.terselog.api.post.dto.response;

import com.devterse.terselog.api.user.entity.User;
import lombok.Getter;

// 게시글·댓글 작성자 공개 정보. 비로그인 조회에도 노출되므로 email·roles는 넣지 않는다.
@Getter
public class AuthorResponse {

    private final Long id;
    private final String nickname;   // 로그인 아이디는 공개하지 않는다. 탈퇴 회원은 "탈퇴한 회원"

    public AuthorResponse(User user) {
        this.id = user.getId();
        this.nickname = user.getDisplayName();
    }

    public static AuthorResponse of(User user) {
        return new AuthorResponse(user);
    }
}
