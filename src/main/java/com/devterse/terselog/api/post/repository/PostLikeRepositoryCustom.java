package com.devterse.terselog.api.post.repository;

// 벌크 DELETE는 QueryDSL로 둔다. 메서드 이름 delete 쿼리는 엔티티를 읽어 하나씩 지우므로 벌크가 아니다
// (이 인터페이스의 구현이 Spring Data의 메서드 이름 해석보다 우선한다)
public interface PostLikeRepositoryCustom {

    int deleteByPostIdAndUserId(Long postId, Long userId);

    int deleteAllByPostId(Long postId);
}
