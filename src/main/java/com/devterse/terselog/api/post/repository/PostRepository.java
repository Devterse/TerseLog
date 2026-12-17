package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.Post;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostRepository extends JpaRepository<Post, Long>, PostRepositoryCustom {

    boolean existsByBoardId(Long boardId);

    // 이미지 사용 여부 확인(ImageReferenceConfig). 본문 LIKE '%text%'라 tb_post 전체를 읽는다: 이미지 삭제·야간 정리에서만 쓴다
    boolean existsByContentContaining(String text);

    // 좋아요·취소용. 게시글 행을 먼저 배타 락으로 잡아 같은 글의 좋아요 처리를 차례로 실행한다.
    // 잡지 않으면 좋아요 INSERT의 FK 검사(게시글 행 공유 락)와 likeCnt UPDATE(배타 락)가 동시 요청끼리 데드락을 낸다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :id")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);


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

    // 좋아요 수도 원자적으로 갱신한다
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.likeCnt = p.likeCnt + 1 where p.id = :id")
    int incrementLikeCount(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.likeCnt = case when p.likeCnt > 0 then p.likeCnt - 1 else 0 end where p.id = :id")
    int decrementLikeCount(@Param("id") Long id);

    @Query("select p.likeCnt from Post p where p.id = :id")
    int findLikeCountById(@Param("id") Long id);

}
