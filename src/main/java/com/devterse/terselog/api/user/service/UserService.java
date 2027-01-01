package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserJoinedEvent;
import com.devterse.terselog.api.user.event.UserAdminRevokedEvent;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final UserJoinRateLimiter joinRateLimiter;
    // Redis 호출이 있는 메서드(join)에서 DB 작업만 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;

    //사용자 가입
    //횟수 제한(Redis)은 트랜잭션 밖에서 DB 조회 전에 센다(중복 확인으로 이메일을 대량 조회하지 못하게, Redis 장애 때 DB 연결을 쥔 채 기다리지 않게).
    //bcrypt 해시도 트랜잭션 밖에서 만든다(연결을 쥐는 시간을 줄인다). 중복 확인·저장·이벤트 발행만 트랜잭션으로 감싼다
    //(UserJoinedEvent 리스너는 이 트랜잭션 안에서 실행돼야 한다, MANDATORY)
    public Long join(UserJoin request, String clientIp) {
        joinRateLimiter.check(clientIp);
        if (User.isReservedNickname(request.getNickname())) {
            throw UserException.nicknameReserved();
        }
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        return transaction.execute(status -> {
            User user = saveNewUser(request.getEmail(), request.getNickname(), encodedPassword, false);
            // 인증 메일 발송(또는 인증을 요구하지 않는 설정이면 바로 인증 처리)은 auth가 이 이벤트를 받아 한다
            eventPublisher.publishEvent(new UserJoinedEvent(user.getId(), user.getEmail()));
            return user.getId();
        });
    }

    //소셜 로그인 가입. 비밀번호가 없고, 이메일은 제공자(구글·GitHub)가 확인했으므로 인증된 상태로 저장한다(인증 메일 없음)
    //계정 연결까지 한 트랜잭션이어야 하므로 auth(OAuthService)의 트랜잭션 안에서 부른다. 횟수 제한은 부르는 쪽이 트랜잭션 전에 센다
    @Transactional(propagation = Propagation.MANDATORY)
    public User joinWithVerifiedEmail(String email, String nickname) {
        if (User.isReservedNickname(nickname)) {
            throw UserException.nicknameReserved();
        }
        return saveNewUser(email, nickname, User.NO_PASSWORD, true);
    }

    private User saveNewUser(String email, String nickname, String encodedPassword, boolean emailVerified) {
        if (userRepository.existsByEmail(email)) {
            throw UserException.emailDuplicate();
        }
        if (userRepository.existsByNickname(nickname)) {
            throw UserException.nicknameDuplicate();
        }
        User user = User.builder()
                .email(email)
                .nickname(nickname)
                .password(encodedPassword)
                .roles(Collections.singleton(Role.USER))
                .emailVerified(emailVerified)
                .build();
        userRepository.save(user);
        return user;
    }

    //사용자 조회 (본인 또는 관리자. 이메일·권한이 포함되므로 타인은 조회할 수 없다)
    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        return UserResponse.of(findUser(id));
    }

    //사용자 목록 조회 (ADMIN 전용은 SecurityConfig에서 막는다). 탈퇴(익명화) 회원은 제외한다
    @Transactional(readOnly = true)
    public Page<UserResponse> getAllUsers(Pageable pageable) {
        return userRepository.findAllByDeletedFalseOrderByIdAsc(pageable).map(UserResponse::of);
    }

    //회원 탈퇴 (본인 또는 관리자)
    //엔드포인트는 auth에 있고, 본인 확인을 마친 뒤 트랜잭션 밖에서 부른다
    //(CredentialService.withdraw는 현재 비밀번호, OAuthService.withdraw는 연결된 소셜 계정으로 확인한다)
    //(이 메서드가 READ_COMMITTED 트랜잭션을 직접 시작해야 하므로, 다른 트랜잭션 안에서 부르지 않는다)
    //공개한 글과 댓글은 남기고 회원은 익명화한다(작성자는 "탈퇴한 회원"으로 보인다). Access Token은 토큰 버전 증가로 무효화한다.
    //Refresh Token·소셜 계정 연결(auth), 임시저장·나만 보기 글(post), 일정·알림(schedule)의 정리는 탈퇴 이벤트를 받은 도메인이 한다(UserWithdrawnEvent).
    //관리자를 탈퇴시키면 활성 관리자 수가 줄 수 있으므로 lockAdminsAnd로 관리자 행을 잠근 뒤 마지막 관리자인지 확인한다(READ_COMMITTED 이유는 lockAdminsAnd).
    //관리자의 타인 탈퇴는 필터가 읽은 권한이 락을 기다리는 동안 회수됐을 수 있으므로, 잠근 행 기준으로 호출자가 지금도 활성 관리자인지 다시 확인한다
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteUser(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        Long actorId = SecurityUtil.getLoginUserId();
        List<User> locked = lockAdminsAnd(id, actorId);
        if (!actorId.equals(id)) {
            requireActiveAdmin(locked, actorId);
        }
        User user = findActive(locked, id).orElseThrow(UserException::notFound);
        if (user.isAdmin() && countActiveAdmins(locked) <= 1) {
            log.info("마지막 관리자 탈퇴 거부: actorId={}, targetId={}", actorId, id);
            throw UserException.lastAdmin();
        }
        user.withdraw();
        eventPublisher.publishEvent(new UserWithdrawnEvent(id));
    }

    //프로필(닉네임) 수정 (본인 또는 관리자). 이메일은 현재 비밀번호 확인이 필요해 auth(CredentialService)가 바꾼다
    @Transactional
    public void editUser(Long id, UserEdit request) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        User user = findUser(id);

        // 호출자가 아니라 이름을 쓸 회원이 관리자인지 본다(관리자가 일반 회원에게 붙여 주는 것도 막는다)
        if (!user.isAdmin() && User.isReservedNickname(request.getNickname())) {
            throw UserException.nicknameReserved();
        }
        if (userRepository.existsByNicknameAndIdNot(request.getNickname(), id)) {
            throw UserException.nicknameDuplicate();
        }

        user.changeNickname(request.getNickname());
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser() {
        return UserResponse.of(findUser(SecurityUtil.getLoginUserId()));
    }

    //회원 권한 변경 (ADMIN 전용은 SecurityConfig에서 막고, 호출자가 지금도 활성 관리자인지는 락을 잡은 뒤 DB 값으로 다시 확인한다)
    //자기 자신은 바꿀 수 없다(실수로 마지막 관리자가 스스로 내려오는 것을 막는다). 같은 역할이면 아무것도 하지 않는다(멱등).
    //회수는 관리자 수를 줄이므로 탈퇴와 같은 락(lockAdminsAnd)을 쓴다. 부여는 호출자·대상만 잠가도 되지만 경로를 하나로 둔다
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void changeRole(Long id, Role role) {
        Long actorId = SecurityUtil.getLoginUserId();
        if (actorId.equals(id)) {
            throw UserException.selfRoleChange();
        }
        List<User> locked = lockAdminsAnd(id, actorId);
        requireActiveAdmin(locked, actorId);
        User target = findActive(locked, id).orElseThrow(UserException::notFound);
        Role before = target.getRole();
        if (before == role) {
            return;
        }
        // 호출자(대상과 다른 활성 관리자)를 잠가 두었으므로 회수해도 활성 관리자는 1명 이상 남는다
        target.changeRole(role);
        if (before == Role.ADMIN) {
            eventPublisher.publishEvent(new UserAdminRevokedEvent(id));
        }
        // 감사 로그는 DB 반영(충돌 시 여기서 예외)이 끝난 뒤 남긴다. 이메일은 남기지 않는다
        userRepository.flush();
        log.info("회원 권한 변경: actorId={}, targetId={}, {} -> {}", actorId, id, before, role);
    }

    private User findUser(Long id) {
        return userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
    }

    /**
     * 관리자 수를 바꿀 수 있는 작업(역할 변경·탈퇴)의 첫 단계. 활성 관리자 전체와 관련 회원(대상·호출자)을 id 오름차순으로 배타 락을 잡고,
     * 잠근 행을 돌려준다(없는 id는 빠지고, 탈퇴 회원은 포함된다). 모든 경로가 같은 순서로 잡으므로 서로 데드락을 내지 않고 차례로 실행된다
     * (서로 회수, 동시 본인 탈퇴, 회수와 탈퇴 동시).
     * <p>
     * 관리자 id는 락 없이 먼저 읽는다(id만 읽어 엔티티를 올리지 않는다). 그 사이 새로 생긴 관리자는 잠그지 못하지만, 잠근 행 중 활성 관리자만 세므로
     * 판단이 보수적일 뿐 틀리지 않는다. 관리자를 줄이는 다른 트랜잭션은 이미 잠근 관리자 행을 기다리기 때문이다.
     * <p>
     * 호출하는 메서드는 READ_COMMITTED여야 한다. MariaDB 기본 REPEATABLE READ는 첫 일반 SELECT의 스냅샷을 계속 써서,
     * 락을 기다린 뒤 읽는 역할(EAGER roles의 별도 SELECT)이 다른 트랜잭션이 커밋한 변경을 보지 못한다.
     */
    private List<User> lockAdminsAnd(Long... userIds) {
        Set<Long> ids = new TreeSet<>(List.of(userIds));
        userRepository.findAllByRolesContainingAndDeletedFalse(Role.ADMIN)
                .forEach(admin -> ids.add(admin.getId()));
        return userRepository.findAllByIdForUpdate(ids);
    }

    private static void requireActiveAdmin(List<User> locked, Long actorId) {
        if (findActive(locked, actorId).filter(User::isAdmin).isEmpty()) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
    }

    private static Optional<User> findActive(List<User> users, Long id) {
        return users.stream().filter(user -> user.getId().equals(id) && !user.isDeleted()).findFirst();
    }

    private static long countActiveAdmins(List<User> users) {
        return users.stream().filter(user -> user.isAdmin() && !user.isDeleted()).count();
    }
}
