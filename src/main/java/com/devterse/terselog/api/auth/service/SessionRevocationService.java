package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 회원의 세션(Access·Refresh Token)을 끊는다.
 * {@link #revokeAllSessions}는 호출한 쪽 트랜잭션이 예외로 롤백되어도 반영되도록 새 트랜잭션(REQUIRES_NEW)으로 커밋한다.
 * 같은 클래스 안에서 호출하면 프록시가 적용되지 않으므로 별도 빈으로 둔다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionRevocationService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    /**
     * tokenVersion을 올려 기존 Access Token을 무효화하고, 커밋 후 Refresh Token을 일괄 삭제한다.
     * 일괄 삭제 전에 /refresh로 저장된 토큰은 저장된 버전 불일치로 거부된다(AuthService).
     * 회원이 없거나 탈퇴했으면 아무것도 하지 않는다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeAllSessions(Long userId) {
        userRepository.findByIdAndDeletedFalse(userId).ifPresent(user -> {
            user.increaseTokenVersion();
            deleteRefreshTokensAfterCommit(userId);
        });
    }

    /**
     * 회원의 Refresh Token 일괄 삭제를 현재 트랜잭션의 커밋 후로 미룬다. 롤백되면 실행하지 않는다(세션이 끊기지 않는다).
     * 새 트랜잭션을 열지 않으므로 트랜잭션 안에서 호출해야 한다(비밀번호 변경·탈퇴·{@link #revokeAllSessions}).
     * 삭제에 실패해도 /refresh의 토큰 버전 비교(tokenVersion 증가)와 회원 없음 401(탈퇴)로 막히므로 커밋된 요청을 실패시키지 않는다.
     */
    public void deleteRefreshTokensAfterCommit(Long userId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    refreshTokenRepository.deleteAllByUserId(userId);
                } catch (RuntimeException e) {
                    log.error("Refresh Token 일괄 삭제 실패: userId={}", userId, e);
                }
            }
        });
    }
}
