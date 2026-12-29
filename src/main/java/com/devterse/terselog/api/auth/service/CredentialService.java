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
 * 자격 증명 관리: 비밀번호 변경, 계정(로그인에 쓰는 이메일) 변경, 탈퇴(docs/auth.md "비밀번호 변경·계정 변경·탈퇴").
 * 모두 요청한 사람(호출자)의 현재 비밀번호를 확인한다. 탈취한 Access Token만으로 계정을 빼앗거나 없애지 못하게 하기 위해서이고,
 * 관리자가 타인을 바꿀 때는 관리자 자신의 비밀번호다. URL은 회원 아래 있고 응답 코드도 user의 것을 쓴다(API 계약).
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
     * 현재 비밀번호 확인(Redis, bcrypt)은 트랜잭션 밖에서 끝내고 변경만 트랜잭션에서 한다(그동안 DB 연결을 쥐지 않게).
     * 그 사이 회원이 바뀌었으면(@Version) 확인한 비밀번호가 이미 바뀌었을 수 있으므로 409(1003)로 거부한다.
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
            // 기존 세션을 모두 끊는다: Access Token은 버전 불일치로, Refresh Token은 커밋 후 일괄 삭제로
            user.increaseTokenVersion();
            sessionRevocationService.deleteRefreshTokensAfterCommit(id);
        });
    }

    //계정(로그인에 쓰는 이메일) 변경 (본인 또는 관리자)
    //세션은 끊지 않는다: 인증은 이메일이 아니라 userId로 하므로 기존 토큰이 계속 유효해도 문제가 없다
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
     * 회원 탈퇴 (본인 또는 관리자).
     * <p>
     * 이 메서드에는 {@code @Transactional}을 붙이면 안 된다. deleteUser가 READ_COMMITTED로 자기 트랜잭션을 시작해야 관리자 락(lockAdminsAnd)이
     * 맞게 동작한다. 바깥 트랜잭션이 있으면 그 격리 수준(REPEATABLE READ)을 따르고, 여기서 먼저 읽은 호출자 엔티티가 락 뒤에도 그대로 쓰여
     * 락 전 상태로 권한을 판단한다.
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
     * 현재 비밀번호를 확인한다. 무작위 대입을 막으려고 비교 전에 시도를 먼저 세고(세 기능이 같은 키), 성공하면 초기화한다.
     * <p>
     * 한도를 처음 넘으면 그 회원의 모든 세션을 끊는다. 토큰을 탈취한 쪽이 일부러 틀려 잠금을 유지하는 것을 막기 위해서다
     * (본인은 다시 로그인한 뒤 잠금이 풀리면 바꿀 수 있다).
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
