package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface PostService {

    Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable);
    PostResponse save(Long boardId, PostCreate postCreate);
    PostResponse get(Long postId, String clientIp);
    PostResponse edit(Long postId, PostEdit postEdit);
    void delete(Long postId);
    PostLikeResponse like(Long postId);
    PostLikeResponse unlike(Long postId);
    Page<PostSummaryResponse> getMyPosts(Pageable pageable);

}
