package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, UserRepositoryCustom {
    // 로그인용. 탈퇴 회원(이메일 deleted-{id})도 찾으므로 부르는 쪽이 거른다(CustomUserDetailsService)
    Optional<User> findByEmail(String email);

    // 로그인 잠금 키와 소셜 로그인의 기존 회원 찾기용. id만 읽는다(엔티티를 올리면 비밀번호 해시까지 읽고 roles 조회가 한 번 더 나간다)
    Optional<UserIdOnly> findIdByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Long id);

    boolean existsByNickname(String nickname);

    boolean existsByNicknameAndIdNot(String nickname, Long id);

    // 탈퇴 회원은 조회·수정 대상에서 제외한다
    Optional<User> findByIdAndDeletedFalse(Long id);

    // 비밀번호 재설정·이메일 인증 재발송 메일 요청용. 탈퇴 회원은 이메일이 deleted-{id}라 걸리지 않지만 명시적으로 뺀다
    Optional<User> findByEmailAndDeletedFalse(String email);

    // 전체 회원 목록(ADMIN). 페이지 경계가 흔들리지 않도록 id 순으로 정렬한다
    Page<User> findAllByDeletedFalseOrderByIdAsc(Pageable pageable);

    // 해당 역할의 활성(탈퇴하지 않은) 회원이 있는지. 관리자 부트스트랩이 쓴다
    boolean existsByRolesContainingAndDeletedFalse(Role role);

    /**
     * 해당 역할의 활성 회원 id(락 없음). 관리자 수를 바꿀 수 있는 작업이 잠글 행 목록을 정하는 데 쓴다.
     * 엔티티 대신 id만 읽는다: 엔티티를 먼저 올리면 뒤의 락 조회가 이미 올라간(락 전에 읽은) 인스턴스를 그대로 돌려줘 최신 값을 못 본다.
     */
    List<UserIdOnly> findAllByRolesContainingAndDeletedFalse(Role role);

    interface UserIdOnly {
        Long getId();
    }
}
