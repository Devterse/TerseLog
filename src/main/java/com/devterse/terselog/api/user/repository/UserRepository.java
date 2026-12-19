package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);

    // 로그인 잠금 키용 id만 읽는다(엔티티를 올리면 비밀번호 해시까지 읽고 roles 조회가 한 번 더 나간다)
    Optional<UserIdOnly> findIdByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByUsernameAndIdNot(String username, Long id);

    boolean existsByEmailAndIdNot(String email, Long id);

    boolean existsByNickname(String nickname);

    boolean existsByNicknameAndIdNot(String nickname, Long id);

    // 탈퇴 회원은 조회·수정 대상에서 제외한다
    Optional<User> findByIdAndDeletedFalse(Long id);

    // 비밀번호 재설정 메일 요청용. 탈퇴 회원은 이메일이 deleted-{id}라 걸리지 않지만 명시적으로 뺀다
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

    /**
     * 회원 행들을 id 오름차순으로 배타 락(SELECT ... FOR UPDATE)으로 잡는다. 모든 경로가 같은 순서로 잡아 데드락을 막는다.
     * 탈퇴 회원도 포함해 돌려주므로 호출한 쪽이 탈퇴 여부를 확인한다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<User> findAllByIdInOrderByIdAsc(Collection<Long> ids);

    interface UserIdOnly {
        Long getId();
    }
}
