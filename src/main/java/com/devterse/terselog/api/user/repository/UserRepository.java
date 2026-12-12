package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByUsernameAndIdNot(String username, Long id);

    boolean existsByEmailAndIdNot(String email, Long id);

    boolean existsByNickname(String nickname);

    boolean existsByNicknameAndIdNot(String nickname, Long id);

    // 탈퇴 회원은 조회·수정 대상에서 제외한다
    Optional<User> findByIdAndDeletedFalse(Long id);

    // 전체 회원 목록(ADMIN). 페이지 경계가 흔들리지 않도록 id 순으로 정렬한다
    Page<User> findAllByDeletedFalseOrderByIdAsc(Pageable pageable);

}
