package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

public interface PostRepositoryCustom {

    Optional<Post> findPostById(Long id);

    Page<Post> getList(Long boardId, PostSearch searchDto, Pageable pageable);

    Page<Post> findByUserId(Long userId, Pageable pageable);


}
