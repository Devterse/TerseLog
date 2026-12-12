package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

public interface CommentRepositoryCustom {

    Page<Comment> findParentComments(Long postId, Pageable pageable);

    Page<Comment> findRepliesByParentId(Long parentId, Pageable pageable);

    Optional<Comment> findCommentById(Long id);

    /** 부모 댓글 ID별 대댓글 수. 대댓글이 없는 ID는 결과에 없다. */
    Map<Long, Long> countRepliesByParentIds(Collection<Long> parentIds);

    /** 회원이 쓴 댓글(삭제 표시된 댓글 제외), 최신순 */
    Page<MyCommentResponse> findByUserId(Long userId, Pageable pageable);

}
