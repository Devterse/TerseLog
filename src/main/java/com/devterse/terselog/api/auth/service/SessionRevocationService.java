package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.user.event.UserAdminRevokedEvent;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 회원의 세션(Access·Refresh Token)을 끊는다. 무효화는 항상 새 트랜잭션에서 해, 부르는 쪽 트랜잭션이 롤백돼도 남는다.
 * <ul>
 *   <li>{@link #revokeAllSessions}: 모든 기기 로그아웃(AuthService.logoutAll). 동시 수정 충돌은 예외로 전파된다(409).</li>
 *   <li>{@link #revokeAllSessionsOrDeleteRefresh}: Refresh 재사용 탐지(AuthService.refresh)·비밀번호 변경 잠금(CredentialService).
 *       무효화에 실패하면 Refresh Token만이라도 지우고 예외를 던지지 않는다.</li>
 * </ul>
 */
@Slf4j
@Service
public class SessionRevocationService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TransactionTemplate requiresNew;

    public SessionRevocationService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                                    PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * tokenVersion을 올려 기존 Access Token을 무효화하고, 커밋 후 Refresh Token을 일괄 삭제한다.
     * 일괄 삭제 전에 /refresh로 저장된 토큰은 저장된 버전 불일치로 거부된다(AuthService).
     * 회원이 없거나 탈퇴했으면 아무것도 하지 않는다.
     *
     * @return 무효화했으면 true, 회원이 없거나 탈퇴해 아무것도 하지 않았으면 false
     */
    public boolean revokeAllSessions(Long userId) {
        return Boolean.TRUE.equals(requiresNew.execute(status -> userRepository.findByIdAndDeletedFalse(userId).map(user -> {
            user.increaseTokenVersion();
            deleteRefreshTokensAfterCommit(userId);
            return true;
        }).orElse(false)));
    }

    /**
     * {@link #revokeAllSessions}를 실행하고, 실패하면(동시 수정 충돌 등) Refresh Token만이라도 바로 지운다.
     * 예외를 던지지 않으므로 호출한 쪽은 원래 응답(Refresh 재사용 401, 비밀번호 변경 잠금 429)을 그대로 보낸다.
     */
    public void revokeAllSessionsOrDeleteRefresh(Long userId) {
        try {
            if (revokeAllSessions(userId)) {
                log.warn("회원의 모든 세션 무효화: userId={}", userId);
            }
        } catch (RuntimeException e) {
            log.error("세션 무효화 실패, Refresh Token만 삭제: userId={}", userId, e);
            try {
                refreshTokenRepository.deleteAllByUserId(userId);
            } catch (RuntimeException deleteFailure) {
                log.error("Refresh Token 일괄 삭제 실패: userId={}", userId, deleteFailure);
            }
        }
    }

    /**
     * 회원이 탈퇴하면 커밋 후 Refresh Token을 일괄 삭제한다(Access Token은 탈퇴 시 tokenVersion 증가로 이미 무효).
     * 탈퇴 트랜잭션 안에서 동기로 실행되므로 롤백되면 삭제하지 않는다.
     */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        deleteRefreshTokensAfterCommit(event.userId());
    }

    /**
     * 관리자 권한이 회수되면 커밋 후 Refresh Token을 일괄 삭제한다(Access Token은 회수 시 tokenVersion 증가로 이미 무효).
     * 역할 변경 트랜잭션 안에서 동기로 실행되므로 롤백되면 삭제하지 않는다.
     */
    @EventListener
    public void onUserAdminRevoked(UserAdminRevokedEvent event) {
        deleteRefreshTokensAfterCommit(event.userId());
    }

    /**
     * 회원의 Refresh Token 일괄 삭제를 현재 트랜잭션의 커밋 후로 미룬다. 롤백되면 실행하지 않는다(세션이 끊기지 않는다).
     * 새 트랜잭션을 열지 않으므로 트랜잭션 안에서 호출해야 한다(비밀번호 변경·탈퇴·관리자 권한 회수·{@link #revokeAllSessions}).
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
