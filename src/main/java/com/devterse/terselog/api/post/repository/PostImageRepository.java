package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.PostImage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PostImageRepository extends JpaRepository<PostImage, Long>, PostImageRepositoryCustom {

    List<PostImage> findByPostId(Long postId);
}
