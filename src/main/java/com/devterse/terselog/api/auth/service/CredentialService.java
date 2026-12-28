package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.dto.request.UserWithdraw;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository.AttemptResult;
import com.devterse.terselog.api.common.constant.ResponseCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.api.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.util.Objects;

/**
 * 자격 증명 관리: 비밀번호 변경, 계정(로그인에 쓰는 이메일) 변경, 탈퇴. 모두 현재 비밀번호를 확인하고, 그 확인에 시도 제한·세션 무효화를 쓰므로 auth에 둔다
 * (CLAUDE.md 패키지 구조 규칙: A의 흐름이 B의 정책·저장소를 쓰면 B로 옮긴다). URL은 회원 아래 그대로다.
 * 응답 코드(u004·u006·u008·u009·u010·u013 등)는 API 계약이라 바꾸지 않고 user의 코드를 쓴다(auth → user는 허용 방향).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CredentialService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AttemptLimitRepository attemptLimitRepository;
    private final SessionRevocationService sessionRevocationService;
    private final EmailVerificationService emailVerificationService;
    private final UserService userService;
    // 현재 비밀번호 확인(Redis·bcrypt) 뒤의 변경만 트랜잭션으로 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;

    /*
     * 비밀번호 변경·계정 변경은 탈퇴(withdraw)와 같이 현재 비밀번호 확인(시도 기록은 Redis, 비교는 bcrypt)을 트랜잭션 밖에서 끝내고,
     * 변경만 트랜잭션에서 한다. 트랜잭션은 시작할 때 DB 연결을 잡고 끝날 때까지 놓지 않으므로, 안에서 Redis를 부르면 Redis 장애 때
     * 타임아웃 동안 연결을 쥐고, bcrypt 비교 동안에도 연결을 쥔다.
     * 확인에 쓴 회원(스냅샷)과 트랜잭션 안에서 다시 읽은 회원의 @Version이 다르면 그 사이 다른 변경(비밀번호·계정·탈퇴 등)이 있었으므로
     * 409(1003)로 거부한다(확인한 비밀번호가 이미 바뀌었을 수 있다). 탈퇴했으면 다시 읽을 때 404다.
     */

    //비밀번호 변경 (본인만)
    public void changePassword(Long id, PasswordChange request) {
        if (!SecurityUtil.isCurrentUser(id)) {
            throw AuthException.accessDenied();
        }
        User snapshot = userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
        verifyCurrentPassword(snapshot, request.getCurrentPassword());
        String encodedPassword = passwordEncoder.encode(request.getNewPassword());

        transaction.executeWithoutResult(status -> {
            User user = findUnchanged(snapshot);
            user.changePassword(encodedPassword);
            // 기존 세션을 모두 끊는다: Access Token은 버전 불일치로, Refresh Token은 일괄 삭제로 무효화한다.
            // 일괄 삭제는 커밋 후에 실행하므로 롤백(@Version 충돌 등)되면 세션이 끊기지 않는다.
            // 커밋과 일괄 삭제 사이에 /refresh로 새로 저장된 토큰은 저장된 버전 불일치로 거부된다(AuthService).
            // 회원 정보 수정과 동시에 실행되면 User의 @Version으로 한쪽이 409가 되어 password·tokenVersion이 덮어써지지 않는다.
            user.increaseTokenVersion();
            sessionRevocationService.deleteRefreshTokensAfterCommit(id);
        });
    }

    //계정(로그인에 쓰는 이메일) 변경 (본인 또는 관리자)
    //탈취한 Access Token만으로 이메일을 바꿔 계정을 빼앗지 못하게, 요청한 사람(호출자)의 현재 비밀번호를 확인한다.
    //관리자가 타인의 계정을 바꿀 때는 대상의 비밀번호를 모르므로 관리자 자신의 비밀번호를 확인한다.
    //세션은 끊지 않는다: 인증은 userId로 하므로(이메일은 인증 조회에 쓰지 않음) 기존 토큰이 계속 유효해도 문제가 없다.
    public void changeAccount(Long id, AccountChange request, String clientIp) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw AuthException.accessDenied();
        }
        Long actorId = SecurityUtil.getLoginUserId();
        User actorSnapshot = userRepository.findByIdAndDeletedFalse(actorId).orElseThrow(UserException::notFound);
        verifyCurrentPassword(actorSnapshot, request.getCurrentPassword());
        // 바꿀 때마다 새 주소로 인증 메일이 가므로 메일 한도를 센다
        emailVerificationService.checkEmailChangeAllowed(clientIp);

        transaction.executeWithoutResult(status -> {
            User actor = findUnchanged(actorSnapshot);
            User user = actorId.equals(id) ? actor : userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
            if (userRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
                throw UserException.emailDuplicate();
            }
            if (user.changeAccount(request.getEmail())) {
                // 새 이메일은 확인하지 않았으므로 다시 인증받게 한다(현재 세션은 유지, 다음 로그인부터 인증 필요)
                emailVerificationService.onEmailChanged(user);
            }
        });
    }

    // 트랜잭션 안에서 회원을 다시 읽는다. 탈퇴했으면 404, 비밀번호 확인에 쓴 스냅샷 뒤에 바뀌었으면 409(1003)
    private User findUnchanged(User snapshot) {
        User fresh = userRepository.findByIdAndDeletedFalse(snapshot.getId()).orElseThrow(UserException::notFound);
        if (!Objects.equals(snapshot.getVersion(), fresh.getVersion())) {
            throw CustomException.of(ResponseCode.DATA_CONFLICT);
        }
        return fresh;
    }

    /**
     * 회원 탈퇴 (본인 또는 관리자). 되돌릴 수 없으므로 탈취한 Access Token만으로 계정을 익명화하지 못하게
     * 계정 변경과 같이 요청한 사람(호출자)의 현재 비밀번호를 확인한 뒤 user의 탈퇴 로직({@link UserService#deleteUser})을 부른다.
     * 관리자가 타인을 탈퇴시킬 때는 관리자 자신의 비밀번호를 확인한다.
     * <p>
     * 이 메서드에는 {@code @Transactional}을 붙이지 않는다(붙이면 안 된다). deleteUser는 READ_COMMITTED로 자기 트랜잭션을 시작해야
     * 관리자 감소 작업의 락(lockAdminsAnd)이 맞게 동작한다. 바깥 트랜잭션이 있으면 REQUIRED 전파로 바깥의 격리 수준(기본 REPEATABLE READ)을
     * 따르고, 비밀번호 확인에서 먼저 올린 호출자 엔티티를 락 조회가 그대로 돌려줘 락 뒤 호출자 재확인이 락 전 상태로 판단된다.
     * 그래서 비밀번호 확인은 트랜잭션 밖(회원 조회는 리포지토리의 읽기 전용 트랜잭션)에서 끝내고, bcrypt 비교 동안 DB 락도 잡지 않는다.
     * 확인 뒤 deleteUser의 순서(호출자 재확인 → 대상 404 → 마지막 관리자 409)는 그대로다.
     */
    public void withdraw(Long id, UserWithdraw request) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw AuthException.accessDenied();
        }
        Long actorId = SecurityUtil.getLoginUserId();
        User actor = userRepository.findByIdAndDeletedFalse(actorId).orElseThrow(UserException::notFound);
        verifyCurrentPassword(actor, request.getCurrentPassword());

        userService.deleteUser(id);
    }

    /**
     * 현재 비밀번호를 확인한다. 탈취한 Access Token으로 현재 비밀번호를 무작위 대입하지 못하게, 비교 전에 시도를 먼저 센다
     * (로그인 잠금과 같은 한도·기간, 비밀번호 변경·계정 변경·탈퇴가 같은 키를 쓴다). 실패는 여기서 이미 셌으므로 따로 기록하지 않고,
     * 확인에 성공하면 초기화한다.
     * <p>
     * 한도를 처음 넘으면 그 회원의 모든 세션을 끊는다. 토큰을 탈취한 쪽이 일부러 틀려 잠금을 유지하는 것을 막기 위해서다
     * (탈취자도 쫓겨나고, 본인은 다시 로그인한 뒤 잠금이 풀리면 바꿀 수 있다).
     * 이 메서드는 트랜잭션 밖에서 불리고(호출부는 확인 뒤의 변경만 트랜잭션으로 감싼다), 세션 무효화는 별도 트랜잭션
     * (SessionRevocationService의 REQUIRES_NEW)으로 실행해 이 요청이 429 예외로 끝나도 무효화는 커밋된다.
     * 무효화에 실패해도(동시 수정 충돌 등) Refresh Token만이라도 지우고 잠금 응답은 그대로 보낸다.
     */
    private void verifyCurrentPassword(User user, String currentPassword) {
        // 소셜 로그인으로 가입해 비밀번호가 없는 회원은 비교할 것이 없다(시도로 세지 않는다)
        if (!user.hasPassword()) {
            throw UserException.passwordNotSet();
        }
        Long userId = user.getId();
        String attemptKey = AttemptLimitRepository.passwordChangeKey(userId);
        AttemptResult attempt = attemptLimitRepository.attempt(attemptKey);
        if (attempt != AttemptResult.ALLOWED) {
            if (attempt == AttemptResult.LOCKED_NOW) {
                log.warn("현재 비밀번호 확인 시도 한도 초과: userId={}", userId);
                sessionRevocationService.revokeAllSessionsOrDeleteRefresh(userId);
            }
            throw UserException.passwordChangeLocked();
        }
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw UserException.passwordIncorrect();
        }
        attemptLimitRepository.reset(attemptKey);
    }
}
