package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;

import java.util.Collection;
import java.util.List;

public interface UserRepositoryCustom {

    // 회원 행들의 배타 락(SELECT ... FOR UPDATE). 이유와 순서는 UserRepositoryImpl 주석
    List<User> findAllByIdForUpdate(Collection<Long> ids);
}
