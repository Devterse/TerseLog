package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository.AttemptResult;
import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.auth.service.SessionRevocationService;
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
    private final LoginAttemptRepository loginAttemptRepository;
    private final SessionRevocationService sessionRevocationService;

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
        sessionRevocationService.deleteRefreshTokensAfterCommit(id);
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
        // 한도를 처음 넘으면 그 회원의 모든 세션을 끊는다. 토큰을 탈취한 쪽이 일부러 틀려 잠금을 유지하는 것을 막기 위해서다
        // (탈취자도 쫓겨나고, 본인은 다시 로그인한 뒤 잠금이 풀리면 바꿀 수 있다).
        // 이 요청은 429 예외로 롤백되므로 세션 무효화는 별도 트랜잭션(REQUIRES_NEW)으로 먼저 커밋한다.
        String attemptKey = LoginAttemptRepository.passwordChangeKey(id);
        AttemptResult attempt = loginAttemptRepository.attempt(attemptKey);
        if (attempt != AttemptResult.ALLOWED) {
            if (attempt == AttemptResult.LOCKED_NOW) {
                revokeAllSessions(id);
            }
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
        sessionRevocationService.deleteRefreshTokensAfterCommit(id);
        return UserResponse.of(user);
    }

    @Override
    public UserResponse getCurrentUser(CustomUserDetails userDetails) {
        if (userDetails == null) {
            throw AuthException.unauthorizedAccess();
        }
        return UserResponse.of(findUser(userDetails.getUserId()));
    }

    //실패해도(동시 수정 충돌 등) 잠금 응답은 그대로 보낸다. 무효화되지 않은 세션은 다음 잠금 기간에 다시 시도된다
    private void revokeAllSessions(Long userId) {
        try {
            sessionRevocationService.revokeAllSessions(userId);
            log.warn("비밀번호 변경 시도 한도 초과로 모든 세션 무효화: userId={}", userId);
        } catch (RuntimeException e) {
            log.error("비밀번호 변경 잠금의 세션 무효화 실패: userId={}", userId, e);
        }
    }

    private User findUser(Long id) {
        return userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
    }
}
