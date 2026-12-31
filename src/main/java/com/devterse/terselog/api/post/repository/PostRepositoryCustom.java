package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.AdjacentPostsResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface PostRepositoryCustom {

    // viewerId는 보는 회원의 id이고 비로그인이면 null이다. 남의 나만 보기 글은 없는 글로 다룬다(docs/post.md "나만 보기")
    Optional<PostResponse> findDetailById(Long id, Long viewerId);

    boolean existsVisibleById(Long id, Long viewerId);

    Optional<AdjacentPostsResponse> findAdjacent(Long id, Long viewerId);

    // boardId가 null이면 모든 게시판. 이때는 최근순만 쓴다(다른 정렬에는 맞는 인덱스가 없다)
    Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable, Long viewerId);

    // 게시글 행 락(SELECT ... FOR UPDATE). 이유와 호출 순서는 PostRepositoryImpl 주석
    Optional<Post> findByIdForUpdate(Long id);

    Optional<Long> lockVisibleById(Long id, Long viewerId);

    // 이 회원의 나만 보기 글을 id 순으로 잠그고 id를 준다
    List<Long> lockPrivateIdsByUserId(Long userId);

    void deleteAllByIds(List<Long> ids);

    // 카운터 원자 UPDATE. 반환값은 갱신된 행 수(없는 글이면 0)
    int incrementViewCount(Long id);

    int incrementCommentCount(Long id);

    int decrementCommentCount(Long id);
}
