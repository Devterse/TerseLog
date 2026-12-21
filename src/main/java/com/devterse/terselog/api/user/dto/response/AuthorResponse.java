package com.devterse.terselog.api.user.dto.response;

import com.devterse.terselog.api.user.entity.User;
import lombok.Getter;

// 게시글·댓글 작성자 공개 정보. 비로그인 조회에도 노출되므로 email·roles는 넣지 않는다.
@Getter
public class AuthorResponse {

    private final Long id;
    private final String nickname;   // 로그인 아이디는 공개하지 않는다. 탈퇴 회원은 "탈퇴한 회원"

    private AuthorResponse(User user) {
        this.id = user.getId();
        this.nickname = user.getDisplayName();
    }

    // 엔티티 없이 컬럼만 읽는 목록 프로젝션용. 탈퇴 표시는 User.getDisplayName()과 같은 규칙을 따른다
    private AuthorResponse(Long id, String nickname, boolean deleted) {
        this.id = id;
        this.nickname = deleted ? User.WITHDRAWN_DISPLAY_NAME : nickname;
    }

    public static AuthorResponse of(User user) {
        return new AuthorResponse(user);
    }

    public static AuthorResponse of(Long id, String nickname, boolean deleted) {
        return new AuthorResponse(id, nickname, deleted);
    }
}
