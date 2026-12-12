package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.entity.Comment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommentRepository extends JpaRepository<Comment, Long>, CommentRepositoryCustom {


    boolean existsByIdAndPostId(Long id, Long postId);

    /** 대댓글이 하나라도 있는지(대댓글 목록 전체를 읽지 않고 확인) */
    boolean existsByParentId(Long parentId);

    // 게시글 삭제용 벌크 DELETE. parent_id FK 때문에 대댓글 -> 부모 댓글 순서로 호출한다.
    // 이 흐름에서는 Comment 엔티티를 영속성 컨텍스트에 올리지 않으므로 clear하지 않는다(로드한 Post가 detach되지 않게)
    @Modifying(flushAutomatically = true)
    @Query("delete from Comment c where c.post.id = :postId and c.parent is not null")
    int deleteRepliesByPostId(@Param("postId") Long postId);

    @Modifying(flushAutomatically = true)
    @Query("delete from Comment c where c.post.id = :postId")
    int deleteAllByPostId(@Param("postId") Long postId);
}
