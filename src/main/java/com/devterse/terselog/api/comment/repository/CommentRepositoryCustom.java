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

    // 게시글 삭제용 벌크 DELETE(QueryDSL). 메서드 이름 delete 쿼리는 엔티티를 읽어 하나씩 지우므로 벌크가 아니다
    // (이 인터페이스의 구현이 Spring Data의 메서드 이름 해석보다 우선한다). 반환값은 지운 행 수
    int deleteRepliesByPostId(Long postId);

    int deleteAllByPostId(Long postId);

}
