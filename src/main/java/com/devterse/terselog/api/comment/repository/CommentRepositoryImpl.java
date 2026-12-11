package com.devterse.terselog.api.comment.repository;

import com.devterse.terselog.api.comment.entity.Comment;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.util.List;
import java.util.Optional;

import static com.devterse.terselog.api.comment.entity.QComment.*;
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
                .orderBy(comment.createAt.desc())   //최신순 정렬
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
}
