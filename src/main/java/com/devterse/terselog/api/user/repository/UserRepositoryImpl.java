package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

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
}
