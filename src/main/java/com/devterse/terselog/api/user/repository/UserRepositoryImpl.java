package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import static com.devterse.terselog.api.user.entity.QUser.user;

@RequiredArgsConstructor
public class UserRepositoryImpl implements UserRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    /**
     * 회원 행들을 id 오름차순으로 배타 락(SELECT ... FOR UPDATE)으로 잡는다. 모든 경로가 같은 순서로 잡아 데드락을 막는다.
     * 탈퇴 회원도 포함해 돌려주므로 호출한 쪽이 탈퇴 여부를 확인한다.
     */
    @Override
    public List<User> findAllByIdForUpdate(Collection<Long> ids) {
        return jpaQueryFactory
                .selectFrom(user)
                .where(user.id.in(ids))
                .orderBy(user.id.asc())
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetch();
    }

    /**
     * 가입하고 인증하지 않은 채 버려진 회원 id를 id 오름차순으로 afterId 다음부터 limit개 읽는다(UnverifiedUserCleaner).
     * {@code version = 0}(가입 INSERT 뒤 한 번도 UPDATE되지 않음)을 함께 건다: 인증한 적 있는 회원이 이메일을 바꿔 미인증이 된 경우
     * (글·댓글이 있을 수 있음)는 인증·이메일 변경 UPDATE로 version이 0보다 커서 대상이 아니다.
     * 미인증 회원은 로그인할 수 없으므로 version 0인 미인증 회원은 글·댓글·이미지를 만든 적이 없다.
     */
    @Override
    public List<Long> findAbandonedUnverifiedIds(LocalDateTime cutoff, long afterId, int limit) {
        return jpaQueryFactory
                .select(user.id)
                .from(user)
                .where(user.id.gt(afterId),
                        user.emailVerified.isFalse(),
                        user.deleted.isFalse(),
                        user.version.eq(0L),
                        user.createAt.lt(cutoff))
                .orderBy(user.id.asc())
                .limit(limit)
                .fetch();
    }
}
