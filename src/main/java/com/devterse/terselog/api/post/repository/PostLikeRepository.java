package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.PostLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostLikeRepository extends JpaRepository<PostLike, Long> {

    boolean existsByPostIdAndUserId(Long postId, Long userId);

    // 동시에 취소해도 한 요청만 1을 받도록 벌크 DELETE로 지운다. 반환값은 지운 행 수
    @Modifying(flushAutomatically = true)
    @Query("delete from PostLike l where l.post.id = :postId and l.user.id = :userId")
    int deleteByPostIdAndUserId(@Param("postId") Long postId, @Param("userId") Long userId);

    // 게시글 삭제용 벌크 DELETE(FK 때문에 게시글보다 먼저 지운다)
    @Modifying(flushAutomatically = true)
    @Query("delete from PostLike l where l.post.id = :postId")
    int deleteAllByPostId(@Param("postId") Long postId);
}
