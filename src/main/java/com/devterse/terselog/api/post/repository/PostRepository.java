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

    // 게시글 수정·삭제용. 엔티티가 필요한 변경만 쓴다(본문까지 읽으므로 락만 필요하면 아래 가벼운 락 쿼리를 쓴다).
    // 게시글에 딸린 행을 바꾸는 다른 변경과 같은 순서로 게시글 행을 먼저 배타 락으로 잡는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :id")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);

    // 좋아요·취소용 게시글 행 락. 잡지 않으면 좋아요 INSERT의 FK 검사(게시글 행 공유 락)와 likeCnt UPDATE(배타 락)가
    // 동시 요청끼리 데드락을 낸다. 엔티티(본문 TEXT 포함) 대신 잠근 시점의 좋아요 수만 읽어 응답 계산에 쓴다.
    // JPQL 스칼라 조회 + @Lock은 Hibernate가 FOR UPDATE를 보장하지 않을 수 있어 네이티브로 쓴다. 없는 글이면 empty.
    // 아래 두 락 쿼리는 트랜잭션의 첫 DB 쿼리로 부른다(네이티브 쿼리 전 자동 flush로 대기 중인 자식 INSERT가 락보다 먼저 나가면 락 순서가 깨진다)
    @Query(value = "SELECT like_cnt FROM tb_post WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Integer> findLikeCountByIdForUpdate(@Param("id") Long id);

    // 댓글 등록·수정·삭제용 게시글 행 락. 엔티티가 필요 없으므로 id만 읽어 락만 잡는다(이유는 위와 같다). 없는 글이면 empty
    @Query(value = "SELECT id FROM tb_post WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Long> lockById(@Param("id") Long id);

    // Redis에 모아 둔 조회수 증가분을 반영한다(PostViewCountFlusher). DB에서 원자적으로 더하므로 다른 카운터 갱신과 섞여도 누락이 없다.
    // 반영 트랜잭션은 엔티티를 읽지 않으므로 flush·clear가 필요 없다. 반환값은 갱신된 행 수(지워진 글이면 0)
    @Modifying
    @Query("update Post p set p.viewCnt = p.viewCnt + :delta where p.id = :id")
    int addViewCount(@Param("id") Long id, @Param("delta") int delta);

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

}
