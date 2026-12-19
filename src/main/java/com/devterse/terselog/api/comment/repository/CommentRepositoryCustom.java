package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.Map;

public interface CommentRepositoryCustom {

    Page<CommentResponse> findParentComments(Long postId, Pageable pageable);

    Page<CommentResponse> findRepliesByParentId(Long parentId, Pageable pageable);

    /** 부모 댓글 ID별 대댓글 수. 대댓글이 없는 ID는 결과에 없다. */
    Map<Long, Long> countRepliesByParentIds(Collection<Long> parentIds);

}
