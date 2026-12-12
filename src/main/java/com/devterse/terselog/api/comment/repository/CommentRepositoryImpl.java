package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.comment.dto.response.QMyCommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import com.querydsl.core.Tuple;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;

import static com.devterse.terselog.api.comment.entity.QComment.*;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.*;

@RequiredArgsConstructor
public class CommentRepositoryImpl implements CommentRepositoryCustom{

    private final JPAQueryFactory jpaQueryFactory;

    @Override
    public Page<Comment> findParentComments(Long postId, Pageable pageable) {
        List<Comment> comments = jpaQueryFactory
                .selectFrom(comment)
                .join(comment.user, user).fetchJoin()
                .where(comment.post.id.eq(postId)
                        .and(comment.parent.isNull()))   //부모 댓글만 조회
                .orderBy(comment.createAt.desc(), comment.id.desc())   //최신순 정렬(같은 시각이면 id로 순서 고정)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> count = jpaQueryFactory
                .select(comment.count())
                .from(comment)
                .where(comment.post.id.eq(postId).and(comment.parent.isNull()));

        return PageableExecutionUtils.getPage(comments, pageable, count::fetchOne);
    }

    @Override
    public Page<Comment> findRepliesByParentId(Long parentId, Pageable pageable) {
        List<Comment> replies = jpaQueryFactory
                .selectFrom(comment)
                .join(comment.user, user).fetchJoin()
                .where(comment.parent.id.eq(parentId))
                .orderBy(comment.createAt.asc(), comment.id.asc())   //대댓글은 대화 흐름대로 오래된 순
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> count = jpaQueryFactory
                .select(comment.count())
                .from(comment)
                .where(comment.parent.id.eq(parentId));

        return PageableExecutionUtils.getPage(replies, pageable, count::fetchOne);
    }

    @Override
    public Optional<Comment> findCommentById(Long id) {
        Comment result = jpaQueryFactory.selectFrom(comment)
                .join(comment.user, user).fetchJoin()
                .where(comment.id.eq(id))
                .fetchOne();

        return Optional.ofNullable(result);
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

    @Override
    public Page<MyCommentResponse> findByUserId(Long userId, Pageable pageable) {
        // 게시글은 엔티티로 읽지 않고 id·제목만 읽는다(본문 TEXT를 댓글마다 읽지 않게)
        List<MyCommentResponse> comments = jpaQueryFactory
                .select(new QMyCommentResponse(comment.id, post.id, post.title, comment.parent.id, comment.content,
                        comment.createAt, comment.updateAt))
                .from(comment)
                .join(comment.post, post)
                .where(comment.user.id.eq(userId), comment.deleted.isFalse())
                .orderBy(comment.createAt.desc(), comment.id.desc())
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> count = jpaQueryFactory
                .select(comment.count())
                .from(comment)
                .where(comment.user.id.eq(userId), comment.deleted.isFalse());

        return PageableExecutionUtils.getPage(comments, pageable, count::fetchOne);
    }
}
