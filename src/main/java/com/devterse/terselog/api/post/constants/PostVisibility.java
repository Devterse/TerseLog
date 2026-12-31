package com.devterse.terselog.api.post.constants;

/**
 * 게시글을 볼 수 있는 사람. 나만 보기 글은 남에게(ADMIN 포함) 없는 글과 같다(docs/post.md "나만 보기").
 * 상수를 추가하면 tb_post·tb_post_draft의 visibility ENUM 목록도 Flyway로 함께 바꾼다.
 */
public enum PostVisibility {

    PUBLIC,     // 누구나
    PRIVATE;    // 작성자만

    public static final PostVisibility DEFAULT = PUBLIC;
}
