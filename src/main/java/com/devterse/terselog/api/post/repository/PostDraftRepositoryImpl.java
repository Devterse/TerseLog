package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.dto.response.PostDraftSummaryResponse;
import com.devterse.terselog.api.post.dto.response.QPostDraftSummaryResponse;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;

import java.util.List;

import static com.devterse.terselog.api.board.entity.QBoard.board;
import static com.devterse.terselog.api.post.entity.QPostDraft.postDraft;

@RequiredArgsConstructor
public class PostDraftRepositoryImpl implements PostDraftRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    // 최근에 저장한 순서. 한 회원이 PostDraft.MAX_PER_USER개까지만 가지므로 나누지 않고 모두 읽는다
    @Override
    public List<PostDraftSummaryResponse> findSummaries(Long userId) {
        return jpaQueryFactory
                .select(new QPostDraftSummaryResponse(postDraft.id, postDraft.title, postDraft.preview,
                        board.id, board.name, postDraft.updateAt))
                .from(postDraft)
                .leftJoin(postDraft.board, board)
                .where(postDraft.user.id.eq(userId))
                .orderBy(postDraft.updateAt.desc(), postDraft.id.desc())
                .fetch();
    }

    // 엔티티를 읽지 않고 지운다. 다른 탭에서 먼저 지웠어도 오류가 나지 않는다
    @Override
    public long deleteMine(Long id, Long userId) {
        return jpaQueryFactory.delete(postDraft)
                .where(postDraft.id.eq(id), postDraft.user.id.eq(userId))
                .execute();
    }

    @Override
    public long deleteAllByUserId(Long userId) {
        return jpaQueryFactory.delete(postDraft).where(postDraft.user.id.eq(userId)).execute();
    }
}
