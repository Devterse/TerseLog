package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.constants.PostSearchType;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.dto.response.QPostResponse;
import com.devterse.terselog.api.post.dto.response.QPostSummaryResponse;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;

@RequiredArgsConstructor
public class PostRepositoryImpl implements PostRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    // 게시글 조회. 게시판·작성자는 조인해서 응답에 쓰는 컬럼만 읽는다
    // (작성자 엔티티를 올리면 비밀번호 해시까지 읽고 roles(EAGER) 조회가 한 번 더 나간다)
    @Override
    public Optional<PostResponse> findDetailById(Long id) {
        PostResponse result = jpaQueryFactory
                .select(new QPostResponse(post.id, post.title, post.content,
                        post.viewCnt, post.commentCnt, post.likeCnt,
                        board.id, board.name, board.description, board.writePermission,
                        user.id, user.nickname, user.deleted,
                        post.createAt, post.updateAt))
                .from(post)
                .join(post.board, board)
                .join(post.user, user)
                .where(post.id.eq(id))
                .fetchOne();

        return Optional.ofNullable(result);
    }

    @Override
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        return summaryPage(post.board.id.eq(boardId).and(searchCondition(searchDto)), pageable,
                searchDto.getSortType().toOrder(), post.id.desc());
    }

    @Override
    public Page<PostSummaryResponse> findByUserId(Long userId, Pageable pageable) {
        return summaryPage(post.user.id.eq(userId), pageable, post.createAt.desc(), post.id.desc());
    }

    // 목록 조회 공통: 조건·정렬만 다르고 프로젝션·조인·페이징·count 쿼리는 같다
    private Page<PostSummaryResponse> summaryPage(Predicate condition, Pageable pageable, OrderSpecifier<?>... orders) {
        List<PostSummaryResponse> content = jpaQueryFactory
                .select(summary())
                .from(post)
                .join(post.board, board)
                .join(post.user, user)
                .where(condition)
                .orderBy(orders)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> countQuery = jpaQueryFactory
                .select(post.count())
                .from(post)
                .where(condition);

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    // 목록 항목 프로젝션. 미리보기에 필요한 본문 앞부분만 DB에서 잘라 읽는다(본문 전체 최대 10,000자 x 페이지 크기를 읽지 않게).
    // 게시판·작성자는 조인해서 응답에 쓰는 컬럼만 읽는다(작성자 엔티티 전체·roles 추가 조회 없이)
    private QPostSummaryResponse summary() {
        return new QPostSummaryResponse(post.id, post.title,
                post.content.substring(0, PostSummaryResponse.CONTENT_HEAD_LENGTH),
                post.viewCnt, post.commentCnt, post.likeCnt,
                board.id, board.name, board.description, board.writePermission,
                user.id, user.nickname, user.deleted,
                post.createAt, post.updateAt);
    }

    // 검색어가 없으면 null(조건 무시), 검색 타입이 없으면 모든 타입을 OR로 검색
    private BooleanExpression searchCondition(PostSearch postSearch) {
        String keyword = postSearch.getKeyValue();
        if (keyword == null || keyword.isEmpty()) {
            return null;
        }

        PostSearchType searchType = postSearch.getSearchType();
        if (searchType != null) {
            return searchType.contains(keyword);
        }

        return Arrays.stream(PostSearchType.values())
                .map(type -> type.contains(keyword))
                .reduce(BooleanExpression::or)
                .orElse(null);
    }
}
