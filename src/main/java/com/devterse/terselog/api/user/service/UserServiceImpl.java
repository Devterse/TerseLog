package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.entity.User;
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
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    //사용자 가입
    @Override
    @Transactional
    public Long join(UserJoin request) {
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
        return user.getId();
    }

    //사용자 조회 (본인 또는 관리자. 이메일·권한이 포함되므로 타인은 조회할 수 없다)
    @Override
    public UserResponse getUserById(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        return UserResponse.of(findUser(id));
    }

    //사용자 목록 조회 (ADMIN 전용은 SecurityConfig에서 막는다). 탈퇴(익명화) 회원은 제외한다
    @Override
    public Page<UserResponse> getAllUsers(Pageable pageable) {
        return userRepository.findAllByDeletedFalseOrderByIdAsc(pageable).map(UserResponse::of);
    }

    //회원 탈퇴 (본인 또는 관리자)
    //작성한 글·댓글은 남기고 회원은 익명화한다(작성자는 "탈퇴한 회원"으로 보인다). Access Token은 토큰 버전 증가로 무효화한다.
    //채팅방 퇴장(chat)·Refresh Token 커밋 후 일괄 삭제(auth)는 탈퇴 이벤트를 받은 각 도메인이 같은 트랜잭션에서 한다
    @Override
    @Transactional
    public void deleteUser(Long id) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        User user = findUser(id);
        user.withdraw();
        eventPublisher.publishEvent(new UserWithdrawnEvent(id));
    }

    //사용자 수정 (본인 또는 관리자)
    @Override
    @Transactional
    public void editUser(Long id, UserEdit request) {
        if (!SecurityUtil.isOwnerOrAdmin(id)) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        User user = findUser(id);

        if (userRepository.existsByUsernameAndIdNot(request.getUsername(), id)
                || userRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
            throw UserException.duplicate();
        }
        if (userRepository.existsByNicknameAndIdNot(request.getNickname(), id)) {
            throw UserException.nicknameDuplicate();
        }

        user.edit(request.getUsername(), request.getEmail(), request.getNickname());
    }

    @Override
    public UserResponse getCurrentUser() {
        return UserResponse.of(findUser(SecurityUtil.getLoginUserId()));
    }

    private User findUser(Long id) {
        return userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);
    }
}
