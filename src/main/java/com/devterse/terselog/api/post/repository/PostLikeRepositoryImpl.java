package com.devterse.terselog.api.post.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

import static com.devterse.terselog.api.post.entity.QPostLike.postLike;

@RequiredArgsConstructor
public class PostLikeRepositoryImpl implements PostLikeRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;
    private final EntityManager em;

    // 동시에 취소해도 한 요청만 1을 받도록 벌크 DELETE로 지운다. 대기 중인 변경을 먼저 flush한다. 반환값은 지운 행 수
    @Override
    public int deleteByPostIdAndUserId(Long postId, Long userId) {
        em.flush();
        return Math.toIntExact(jpaQueryFactory
                .delete(postLike)
                .where(postLike.post.id.eq(postId), postLike.user.id.eq(userId))
                .execute());
    }

    // 게시글 삭제용 벌크 DELETE(FK 때문에 게시글보다 먼저 지운다)
    @Override
    public int deleteAllByPostId(Long postId) {
        em.flush();
        return Math.toIntExact(jpaQueryFactory
                .delete(postLike)
                .where(postLike.post.id.eq(postId))
                .execute());
    }
}
