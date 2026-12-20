package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

public interface PostRepositoryCustom {

    Optional<PostResponse> findDetailById(Long id);

    Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable);

    // 게시글 행 락(SELECT ... FOR UPDATE). 이유와 호출 순서는 PostRepositoryImpl 주석
    Optional<Post> findByIdForUpdate(Long id);

    Optional<Integer> findLikeCountByIdForUpdate(Long id);

    Optional<Long> lockById(Long id);

    // 카운터 원자 UPDATE. 반환값은 갱신된 행 수(없는 글이면 0)
    int addViewCount(Long id, int delta);

    int incrementCommentCount(Long id);

    int decrementCommentCount(Long id, int count);

    int incrementLikeCount(Long id);

    int decrementLikeCount(Long id);
}
