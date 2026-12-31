package com.devterse.terselog.api.post.repository;

public interface PostImageRepositoryCustom {

    /** 이미지를 올린 사람이 직접 넣은 글 중에 이 회원(비로그인이면 null)이 볼 수 있는 글이 있는지 */
    boolean existsInVisiblePost(String storedName, Long uploaderId, Long viewerId);
}
