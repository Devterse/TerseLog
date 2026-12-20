package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.entity.Comment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommentRepository extends JpaRepository<Comment, Long>, CommentRepositoryCustom {


    boolean existsByIdAndPostId(Long id, Long postId);

    /** 대댓글이 하나라도 있는지(대댓글 목록 전체를 읽지 않고 확인) */
    boolean existsByParentId(Long parentId);
}
