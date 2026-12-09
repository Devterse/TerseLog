package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.Post;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostRepository extends JpaRepository<Post, Long>, PostRepositoryCustom {

    boolean existsByBoardId(Long boardId);

    boolean existsByUserId(Long userId);

    // DB에서 원자적으로 증가시켜 동시 조회 시 조회수 누락을 막는다. 반환값은 갱신된 행 수(없는 글이면 0)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.viewCnt = p.viewCnt + 1 where p.id = :id")
    int incrementViewCount(@Param("id") Long id);

    // 댓글 수도 DB에서 원자적으로 갱신한다. 대기 중인 댓글 INSERT/DELETE를 먼저 flush하고, 갱신 후 영속성 컨텍스트를 비운다
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.commentCnt = p.commentCnt + 1 where p.id = :id")
    int incrementCommentCount(@Param("id") Long id);

    // 0 미만으로 내려가지 않게 한다
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.commentCnt = case when p.commentCnt > :count then p.commentCnt - :count else 0 end where p.id = :id")
    int decrementCommentCount(@Param("id") Long id, @Param("count") int count);

}
