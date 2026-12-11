package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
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

    List<User> findAllByDeletedFalse();

}
