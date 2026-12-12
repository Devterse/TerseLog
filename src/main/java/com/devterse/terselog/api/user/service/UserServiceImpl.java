package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.ChangePassword;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Collections;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final ChatMemberRepository chatMemberRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginAttemptRepository loginAttemptRepository;

    //사용자 가입
    @Override
    @Transactional
    public UserResponse join(UserJoin request) {
        if (userRepository.existsByUsername(request.getUsername()) || userRepository.existsByEmail(request.getEmail())) {
            throw UserException.duplicate();
        }
        if (userRepository.existsByNickname(request.getNickname())) {
            throw UserException.nicknameDuplicate();
        }

        User user = User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .nickname(request.getNickname())
                .password(passwordEncoder.encode(request.getPassword()))
                .roles(Collections.singleton(Role.USER))
                .build();
        userRepository.save(user);
        return UserResponse.of(user);
    }

    //사용자 조회 (본인 또는 관리자. 이메일·권한이 포함되므로 타인은 조회할 수 없다)
    @Override
    public UserResponse getUserById(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw AuthException.accessDenied();
        }
        return UserResponse.of(findUser(id));
    }

    //사용자 목록 조회 (ADMIN 전용은 SecurityConfig에서 막는다). 탈퇴(익명화) 회원은 제외한다
    @Override
    public Page<UserResponse> getAllUsers(Pageable pageable) {
        return userRepository.findAllByDeletedFalseOrderByIdAsc(pageable).map(UserResponse::of);
    }

    //회원 탈퇴 (본인 또는 관리자)
    //작성한 글·댓글은 남기고 회원은 익명화한다(작성자는 "탈퇴한 회원"으로 보인다). 채팅방에서는 모두 나간다.
    //Access Token은 토큰 버전 증가로, Refresh Token은 커밋 후 일괄 삭제로 무효화한다
    @Override
    @Transactional
    public void deleteUser(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw AuthException.accessDenied();
        }
        User user = findUser(id);
        user.withdraw();
        chatMemberRepository.deactivateAllByUserId(id, LocalDateTime.now());
        deleteRefreshTokensAfterCommit(id);
    }

    //사용자 수정 (본인 또는 관리자)
    @Override
    @Transactional
    public UserResponse editUser(Long id, UserEdit request) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw AuthException.accessDenied();
        }
        User user = findUser(id);

        if (userRepository.existsByUsernameAndIdNot(request.getUsername(), id)
                || userRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
            throw UserException.duplicate();
        }
        if (userRepository.existsByNicknameAndIdNot(request.getNickname(), id)) {
            throw UserException.nicknameDuplicate();
        }

        user.edit(request);
        return UserResponse.of(user);
    }

    //비밀번호 변경 (본인만)
    @Override
    @Transactional
    public UserResponse changePassword(Long id, ChangePassword request) {
        if (!SecurityUtil.isCurrentUser(id)) {
            throw AuthException.accessDenied();
        }
        User user = findUser(id);

        // 탈취한 Access Token으로 현재 비밀번호를 무작위 대입하지 못하게, 비교 전에 시도를 먼저 센다(로그인 잠금과 같은 한도·기간).
        // 실패는 여기서 이미 셌으므로 따로 기록하지 않고, 확인에 성공하면 초기화한다.
        // 한계: 토큰을 탈취한 쪽이 일부러 틀려 잠금을 유지하면 본인도 그동안 비밀번호를 바꿀 수 없다(로그인 잠금 DoS와 같은 성격, 미해결)
        String attemptKey = LoginAttemptRepository.passwordChangeKey(id);
        if (!loginAttemptRepository.tryAttempt(attemptKey)) {
            throw UserException.passwordChangeLocked();
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw UserException.passwordIncorrect();
        }
        loginAttemptRepository.reset(attemptKey);

        user.changePassword(passwordEncoder.encode(request.getNewPassword()));
        // 기존 세션을 모두 끊는다: Access Token은 버전 불일치로, Refresh Token은 일괄 삭제로 무효화한다.
        // 일괄 삭제는 커밋 후에 실행하므로 롤백(@Version 충돌 등)되면 세션이 끊기지 않는다.
        // 커밋과 일괄 삭제 사이에 /refresh로 새로 저장된 토큰은 저장된 버전 불일치로 거부된다(AuthService).
        // editUser와 동시에 실행되면 User의 @Version으로 한쪽이 409가 되어 password·tokenVersion이 덮어써지지 않는다.
        user.increaseTokenVersion();
        deleteRefreshTokensAfterCommit(id);
        return UserResponse.of(user);
    }

    @Override
    public UserResponse getCurrentUser(CustomUserDetails userDetails) {
        if (userDetails == null) {
            throw AuthException.unauthorizedAccess();
        }
        return UserResponse.of(findUser(userDetails.getUserId()));
    }

    //회원의 Refresh Token 일괄 삭제를 커밋 후로 미룬다. 롤백되면 실행하지 않는다.
    private void deleteRefreshTokensAfterCommit(Long userId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // 실패해도 /refresh의 토큰 버전 비교(비밀번호 변경)와 회원 없음 401(탈퇴)로 막히므로 커밋된 요청을 실패시키지 않는다
                try {
                    refreshTokenRepository.deleteAllByUserId(userId);
                } catch (RuntimeException e) {
                    log.error("Refresh Token 일괄 삭제 실패: userId={}", userId, e);
                }
            }
        });
    }

    private User findUser(Long id) {
        return userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
    }
}
