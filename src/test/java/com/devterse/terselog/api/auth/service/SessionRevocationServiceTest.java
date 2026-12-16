package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SessionRevocationServiceTest {

    @Mock UserRepository userRepository;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock PlatformTransactionManager transactionManager;
    @InjectMocks SessionRevocationService service;

    User user;

    @BeforeEach
    void setUp() {
        user = User.builder().username("alice").email("a@a.com").nickname("nick").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private void rollback() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
    }

    @Test
    @DisplayName("revokeAllSessions는 tokenVersion을 올리고, Refresh Token 삭제는 커밋 후에 한다")
    void revoke_increasesVersion_deletesAfterCommit() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));

        boolean revoked = service.revokeAllSessions(1L);

        assertThat(revoked).isTrue();
        assertThat(user.getTokenVersion()).isEqualTo(1);
        verifyNoInteractions(refreshTokenRepository);   // 커밋 전에는 삭제하지 않는다
        commit();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("트랜잭션이 롤백되면 Refresh Token을 삭제하지 않는다")
    void revoke_rollback_noDelete() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));

        service.revokeAllSessions(1L);
        rollback();

        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("회원이 없거나 탈퇴했으면 아무것도 하지 않는다")
    void revoke_missingUser_noop() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());

        boolean revoked = service.revokeAllSessions(1L);

        assertThat(revoked).isFalse();
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        commit();
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("커밋 후 삭제가 실패해도 afterCommit은 예외를 전파하지 않는다")
    void afterCommitFailure_notPropagated() {
        doThrow(new RuntimeException("redis down")).when(refreshTokenRepository).deleteAllByUserId(1L);

        service.deleteRefreshTokensAfterCommit(1L);

        assertThatCode(this::commit).doesNotThrowAnyException();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("deleteRefreshTokensAfterCommit은 커밋 전에는 삭제하지 않고, 롤백이면 삭제하지 않는다")
    void deleteAfterCommit_commitAndRollback() {
        service.deleteRefreshTokensAfterCommit(1L);

        verifyNoInteractions(refreshTokenRepository);
        rollback();
        verifyNoInteractions(refreshTokenRepository);
        commit();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("revokeAllSessionsOrDeleteRefresh는 성공하면 tokenVersion을 올리고 커밋 후 Refresh Token을 지우며 대체 삭제는 하지 않는다")
    void revokeOrDelete_success() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));

        service.revokeAllSessionsOrDeleteRefresh(1L);

        assertThat(user.getTokenVersion()).isEqualTo(1);
        verifyNoInteractions(refreshTokenRepository);
        commit();
        verify(refreshTokenRepository, times(1)).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("revokeAllSessionsOrDeleteRefresh는 무효화가 실패하면 예외 없이 Refresh Token만 바로 삭제한다")
    void revokeOrDelete_revokeFails_deletesRefresh() {
        given(userRepository.findByIdAndDeletedFalse(1L))
                .willThrow(new OptimisticLockingFailureException("conflict"));

        assertThatCode(() -> service.revokeAllSessionsOrDeleteRefresh(1L)).doesNotThrowAnyException();

        verify(refreshTokenRepository).deleteAllByUserId(1L);
        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("revokeAllSessionsOrDeleteRefresh는 무효화도 대체 삭제도 실패하면 예외를 전파하지 않는다")
    void revokeOrDelete_bothFail_noException() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willThrow(new RuntimeException("db down"));
        doThrow(new RuntimeException("redis down")).when(refreshTokenRepository).deleteAllByUserId(1L);

        assertThatCode(() -> service.revokeAllSessionsOrDeleteRefresh(1L)).doesNotThrowAnyException();

        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("revokeAllSessionsOrDeleteRefresh는 없는 회원이면 무효화하지 않고 Refresh Token도 지우지 않는다")
    void revokeOrDelete_missingUser_noDelete() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());

        assertThatCode(() -> service.revokeAllSessionsOrDeleteRefresh(1L)).doesNotThrowAnyException();

        commit();
        verifyNoInteractions(refreshTokenRepository);
        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("관리자 권한 회수 이벤트는 커밋 후에만 Refresh Token을 일괄 삭제한다")
    void adminRevoked_deletesAfterCommit() {
        service.onUserAdminRevoked(new com.devterse.terselog.api.user.event.UserAdminRevokedEvent(1L));

        verifyNoInteractions(refreshTokenRepository);
        commit();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("관리자 권한 회수 트랜잭션이 롤백되면 Refresh Token을 삭제하지 않는다")
    void adminRevoked_rollback_noDelete() {
        service.onUserAdminRevoked(new com.devterse.terselog.api.user.event.UserAdminRevokedEvent(1L));

        rollback();
        verifyNoInteractions(refreshTokenRepository);
    }
}
