package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.PostLike;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostLikeRepository extends JpaRepository<PostLike, Long>, PostLikeRepositoryCustom {

    boolean existsByPostIdAndUserId(Long postId, Long userId);
}
