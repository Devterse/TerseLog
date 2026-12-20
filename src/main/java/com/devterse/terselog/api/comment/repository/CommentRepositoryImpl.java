package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.dto.response.QCommentResponse;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Predicate;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import com.querydsl.core.Tuple;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.devterse.terselog.api.comment.entity.QComment.*;
import static com.devterse.terselog.api.user.entity.QUser.*;

@RequiredArgsConstructor
public class CommentRepositoryImpl implements CommentRepositoryCustom{

    private final JPAQueryFactory jpaQueryFactory;
    private final EntityManager em;

    @Override
    public Page<CommentResponse> findParentComments(Long postId, Pageable pageable) {
        return commentPage(comment.post.id.eq(postId).and(comment.parent.isNull()), pageable,   //부모 댓글만 조회
                comment.createAt.desc(), comment.id.desc());   //최신순 정렬(같은 시각이면 id로 순서 고정)
    }

    @Override
    public Page<CommentResponse> findRepliesByParentId(Long parentId, Pageable pageable) {
        return commentPage(comment.parent.id.eq(parentId), pageable,
                comment.createAt.asc(), comment.id.asc());   //대댓글은 대화 흐름대로 오래된 순
    }

    // 댓글 목록 조회 공통: 조건·정렬만 다르고 프로젝션·조인·페이징·count 쿼리는 같다.
    // 작성자는 조인해서 응답에 쓰는 컬럼만 읽는다(작성자 엔티티를 올리면 비밀번호 해시까지 읽고 roles 조회가 한 번 더 나간다)
    private Page<CommentResponse> commentPage(Predicate condition, Pageable pageable, OrderSpecifier<?>... orders) {
        List<CommentResponse> comments = jpaQueryFactory
                .select(new QCommentResponse(comment.id, comment.post.id, comment.parent.id,
                        comment.content, comment.deleted,
                        user.id, user.nickname, user.deleted,
                        comment.createAt, comment.updateAt))
                .from(comment)
                .join(comment.user, user)
                .where(condition)
                .orderBy(orders)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> count = jpaQueryFactory
                .select(comment.count())
                .from(comment)
                .where(condition);

        return PageableExecutionUtils.getPage(comments, pageable, count::fetchOne);
    }

    // 페이지에 담긴 부모 댓글들의 대댓글 수를 GROUP BY 한 번으로 센다(댓글마다 COUNT하는 N+1 방지)
    @Override
    public Map<Long, Long> countRepliesByParentIds(Collection<Long> parentIds) {
        if (parentIds.isEmpty()) {
            return Map.of();
        }
        List<Tuple> rows = jpaQueryFactory
                .select(comment.parent.id, comment.count())
                .from(comment)
                .where(comment.parent.id.in(parentIds))
                .groupBy(comment.parent.id)
                .fetch();

        return rows.stream().collect(Collectors.toMap(
                row -> row.get(comment.parent.id),
                row -> row.get(comment.count())));
    }

    // 게시글 삭제용 벌크 DELETE. parent_id FK 때문에 대댓글 -> 부모 댓글 순서로 호출한다. 대기 중인 변경을 먼저 flush한다.
    // 이 흐름에서는 Comment 엔티티를 영속성 컨텍스트에 올리지 않으므로 clear하지 않는다(로드한 Post가 detach되지 않게)
    @Override
    public int deleteRepliesByPostId(Long postId) {
        em.flush();
        return Math.toIntExact(jpaQueryFactory
                .delete(comment)
                .where(comment.post.id.eq(postId), comment.parent.isNotNull())
                .execute());
    }

    @Override
    public int deleteAllByPostId(Long postId) {
        em.flush();
        return Math.toIntExact(jpaQueryFactory
                .delete(comment)
                .where(comment.post.id.eq(postId))
                .execute());
    }
}
