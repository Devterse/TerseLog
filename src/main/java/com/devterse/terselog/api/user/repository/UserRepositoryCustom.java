package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface UserRepositoryCustom {

    // 회원 행들의 배타 락(SELECT ... FOR UPDATE). 이유와 순서는 UserRepositoryImpl 주석
    List<User> findAllByIdForUpdate(Collection<Long> ids);

    // 정리 대상 미인증 회원 id(가입 뒤 한 번도 바뀌지 않았고 cutoff 전에 가입). 조건의 이유는 UserRepositoryImpl 주석
    List<Long> findAbandonedUnverifiedIds(LocalDateTime cutoff, long afterId, int limit);
}
