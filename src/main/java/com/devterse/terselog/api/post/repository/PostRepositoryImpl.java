package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.constants.PostSearchType;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.dto.response.QPostResponse;
import com.devterse.terselog.api.post.dto.response.QPostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.querydsl.jpa.impl.JPAUpdateClause;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.user.entity.QUser.user;

public class PostRepositoryImpl implements PostRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;
    private final EntityManager em;
    private final long deferredJoinOffset;

    public PostRepositoryImpl(JPAQueryFactory jpaQueryFactory, EntityManager em,
                              @Value("${app.post.list-deferred-join-offset}") long deferredJoinOffset) {
        this.jpaQueryFactory = jpaQueryFactory;
        this.em = em;
        // 음수는 설정 실수다(0이면 모든 페이지를 두 단계로 읽는다). 조용히 받아들이지 않고 기동 때 막는다
        if (deferredJoinOffset < 0) {
            throw new IllegalArgumentException("app.post.list-deferred-join-offset은 0 이상이어야 한다");
        }
        this.deferredJoinOffset = deferredJoinOffset;
    }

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

    // 게시글 수정·삭제용. 엔티티가 필요한 변경만 쓴다(본문까지 읽으므로 락만 필요하면 아래 가벼운 락 쿼리를 쓴다).
    // 게시글에 딸린 행을 바꾸는 다른 변경과 같은 순서로 게시글 행을 먼저 배타 락으로 잡는다
    @Override
    public Optional<Post> findByIdForUpdate(Long id) {
        return Optional.ofNullable(jpaQueryFactory
                .selectFrom(post)
                .where(post.id.eq(id))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchOne());
    }

    // 좋아요·취소용 게시글 행 락. 잡지 않으면 좋아요 INSERT의 FK 검사(게시글 행 공유 락)와 likeCnt UPDATE(배타 락)가
    // 동시 요청끼리 데드락을 낸다. 엔티티(본문 TEXT 포함) 대신 잠근 시점의 좋아요 수만 읽어 응답 계산에 쓴다. 없는 글이면 empty.
    // 스칼라 조회에도 Hibernate가 FOR UPDATE를 붙인다(select p1_0.like_cnt from tb_post p1_0 where p1_0.id=? for update,
    // 다른 트랜잭션의 같은 글 락을 기다린다: PostConcurrencyDbTest).
    // 아래 두 락 쿼리는 트랜잭션의 첫 DB 쿼리로 부른다(쿼리 전 자동 flush로 대기 중인 변경이 락보다 먼저 나가면 락 순서가 깨진다)
    @Override
    public Optional<Integer> findLikeCountByIdForUpdate(Long id) {
        return Optional.ofNullable(jpaQueryFactory
                .select(post.likeCnt)
                .from(post)
                .where(post.id.eq(id))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchOne());
    }

    // 댓글 등록·수정·삭제용 게시글 행 락. 엔티티가 필요 없으므로 id만 읽어 락만 잡는다(이유는 위와 같다). 없는 글이면 empty
    @Override
    public Optional<Long> lockById(Long id) {
        return Optional.ofNullable(jpaQueryFactory
                .select(post.id)
                .from(post)
                .where(post.id.eq(id))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchOne());
    }

    // Redis에 모아 둔 조회수 증가분을 반영한다(PostViewCountFlusher). DB에서 원자적으로 더하므로 다른 카운터 갱신과 섞여도 누락이 없다.
    // 반영 트랜잭션은 엔티티를 읽지 않으므로 flush·clear가 필요 없다
    @Override
    public int addViewCount(Long id, int delta) {
        return Math.toIntExact(jpaQueryFactory
                .update(post)
                .set(post.viewCnt, post.viewCnt.add(delta))
                .where(post.id.eq(id))
                .execute());
    }

    // 댓글 수도 DB에서 원자적으로 갱신한다
    @Override
    public int incrementCommentCount(Long id) {
        return updateCounter(jpaQueryFactory
                .update(post)
                .set(post.commentCnt, post.commentCnt.add(1))
                .where(post.id.eq(id)));
    }

    // 0 미만으로 내려가지 않게 한다
    @Override
    public int decrementCommentCount(Long id, int count) {
        return updateCounter(jpaQueryFactory
                .update(post)
                .set(post.commentCnt, new CaseBuilder()
                        .when(post.commentCnt.gt(count)).then(post.commentCnt.subtract(count))
                        .otherwise(0))
                .where(post.id.eq(id)));
    }

    // 좋아요 수도 원자적으로 갱신한다
    @Override
    public int incrementLikeCount(Long id) {
        return updateCounter(jpaQueryFactory
                .update(post)
                .set(post.likeCnt, post.likeCnt.add(1))
                .where(post.id.eq(id)));
    }

    @Override
    public int decrementLikeCount(Long id) {
        return updateCounter(jpaQueryFactory
                .update(post)
                .set(post.likeCnt, new CaseBuilder()
                        .when(post.likeCnt.gt(0)).then(post.likeCnt.subtract(1))
                        .otherwise(0))
                .where(post.id.eq(id)));
    }

    // 댓글·좋아요 카운터 UPDATE 공통: 대기 중인 자식 INSERT/DELETE를 먼저 flush하고(중복 좋아요는 여기서 제약 위반),
    // 갱신 후 영속성 컨텍스트를 비운다(벌크 UPDATE는 영속성 컨텍스트를 갱신하지 않으므로 옛 카운터 값이 남지 않게)
    private int updateCounter(JPAUpdateClause update) {
        em.flush();
        long updated = update.execute();
        em.clear();
        return Math.toIntExact(updated);
    }

    // 목록은 OFFSET이 기준값(app.post.list-deferred-join-offset) 미만이면 한 쿼리로, 이상이면 두 단계(지연 조인)로 읽는다.
    // 앞쪽 페이지는 버리는 행이 적어 한 쿼리가 더 빠르고(두 단계는 SQL 왕복이 1개 늘어 1페이지 처리량 -7.9%, VU 50 3회 중앙값),
    // 깊은 페이지만 버리는 행의 전체 행 읽기·조인이 커진다(900페이지 25.7 → 1,120 req/s).
    @Override
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        BooleanExpression condition = post.board.id.eq(boardId).and(searchCondition(searchDto));
        OrderSpecifier<?>[] order = {searchDto.getSortType().toOrder(), post.id.desc()};

        JPAQuery<Long> countQuery = jpaQueryFactory
                .select(post.count())
                .from(post)
                .where(condition);

        if (pageable.getOffset() >= deferredJoinOffset) {
            return getListDeferred(boardId, condition, order, countQuery, pageable);
        }

        List<PostSummaryResponse> content = selectSummary()
                .where(condition)
                .orderBy(order)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    // 두 단계(지연 조인) 목록.
    // 1단계: 조인 없이 그 페이지의 id만 고른다. 검색·정렬 조건은 모두 post 컬럼이고 board·user는 NOT NULL FK 내부 조인이라
    //        조인을 빼도 고르는 행과 순서가 같다. 정렬마다 (board_id, 정렬 기준, id) 인덱스만 읽는다(커버링,
    //        RECENT는 idx_post_board_created, LIKES/COMMENT/HITS는 V10의 idx_post_board_{like,comment,view}_cnt).
    // 2단계: 고른 id(최대 페이지 크기)만 본 컬럼·게시판·작성자를 읽는다. 게시판 조건을 다시 걸어 1·2단계 사이에
    //        다른 게시판으로 옮겨진 글은 빼고, 삭제와 같이 그 페이지만 덜 찬다.
    // 한 쿼리로 읽으면 깊은 OFFSET에서 버리는 행까지 전체 행 읽기와 조인을 한다
    // (글 1만 건 게시판 900페이지 ANALYZE 176ms → id 고르기 1.6ms).
    // QueryDSL JPA는 FROM 서브쿼리·서브쿼리 LIMIT을 지원하지 않아 쿼리를 둘로 나눈다(요청당 SQL 1개 증가).
    private Page<PostSummaryResponse> getListDeferred(Long boardId, BooleanExpression condition, OrderSpecifier<?>[] order,
                                                      JPAQuery<Long> countQuery, Pageable pageable) {
        List<Long> ids = jpaQueryFactory
                .select(post.id)
                .from(post)
                .where(condition)
                .orderBy(order)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        List<PostSummaryResponse> content = ids.isEmpty() ? List.of() : selectSummary()
                .where(post.id.in(ids), post.board.id.eq(boardId))
                .orderBy(order)
                .fetch();

        // count 생략 판단과 전체 개수는 1단계 ids 기준으로 낸다. content로 판단하면 1·2단계 사이에 글이 지워지거나
        // 옮겨져 content가 덜 찼을 때 count를 건너뛰고 total=offset+content 수로 틀리게 계산한다
        Page<Long> idPage = PageableExecutionUtils.getPage(ids, pageable, countQuery::fetchOne);
        return new PageImpl<>(content, pageable, idPage.getTotalElements());
    }

    // 목록 프로젝션 + 게시판·작성자 조인(한 쿼리 경로와 두 단계의 2단계가 같이 쓴다)
    private JPAQuery<PostSummaryResponse> selectSummary() {
        return jpaQueryFactory
                .select(summary())
                .from(post)
                .join(post.board, board)
                .join(post.user, user);
    }

    // 목록 항목 프로젝션. 본문 대신 등록·수정 때 저장한 미리보기 컬럼만 읽는다(본문 최대 10,000자 x 페이지 크기를 읽지 않고,
    // 요청마다 미리보기를 계산하지 않게).
    // 게시판·작성자는 조인해서 응답에 쓰는 컬럼만 읽는다(작성자 엔티티 전체·roles 추가 조회 없이)
    private QPostSummaryResponse summary() {
        return new QPostSummaryResponse(post.id, post.title,
                post.preview,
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
