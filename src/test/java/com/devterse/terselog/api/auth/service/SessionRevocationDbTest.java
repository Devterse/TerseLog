package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * REQUIRES_NEW 트랜잭션이 바깥 트랜잭션의 롤백과 무관하게 커밋되는지 실제 DB로 확인한다. 테스트 전용 MariaDB가 필요하다.
 * 롤백이 아니라 실제 커밋을 확인해야 하므로 테스트 트랜잭션을 쓰지 않고(NOT_SUPPORTED) 만든 회원은 직접 지운다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({SessionRevocationService.class, QueryDslConfig.class, JpaAuditingConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SessionRevocationDbTest {

    @Autowired SessionRevocationService service;
    @Autowired UserRepository userRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;

    Long userId;

    @AfterEach
    void tearDown() {
        if (userId != null) {
            userRepository.deleteById(userId);
        }
    }

    private User saveUser() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User saved = new TransactionTemplate(transactionManager).execute(status -> userRepository.save(
                User.builder().username("s" + suffix).email(suffix + "@t.com").nickname("n" + suffix)
                        .password("enc").roles(Set.of(Role.USER)).build()));
        userId = saved.getId();
        return saved;
    }

    private int tokenVersion() {
        return userRepository.findById(userId).orElseThrow(AssertionError::new).getTokenVersion();
    }

    @Test
    @DisplayName("바깥 트랜잭션이 롤백돼도 REQUIRES_NEW의 tokenVersion 증가는 커밋되어 남고, 그 커밋 후 Refresh Token을 삭제한다")
    void revoke_survivesOuterRollback() {
        saveUser();
        assertThat(tokenVersion()).isZero();
        TransactionTemplate outer = new TransactionTemplate(transactionManager);

        outer.executeWithoutResult(status -> {
            service.revokeAllSessions(userId);
            status.setRollbackOnly();
        });

        assertThat(tokenVersion()).isEqualTo(1);
        verify(refreshTokenRepository).deleteAllByUserId(userId);
    }

    @Test
    @DisplayName("바깥 트랜잭션이 예외로 끝나도 무효화는 남는다")
    void revoke_survivesOuterException() {
        saveUser();
        TransactionTemplate outer = new TransactionTemplate(transactionManager);

        try {
            outer.executeWithoutResult(status -> {
                service.revokeAllSessions(userId);
                throw new IllegalStateException("429 응답 흉내");
            });
        } catch (IllegalStateException expected) {
            // 바깥 트랜잭션은 롤백된다
        }

        assertThat(tokenVersion()).isEqualTo(1);
        verify(refreshTokenRepository).deleteAllByUserId(userId);
    }

    @Test
    @DisplayName("탈퇴한 회원이면 아무것도 바꾸지 않는다")
    void revoke_withdrawnUser_noop() {
        saveUser();
        new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> userRepository.findById(userId).orElseThrow(AssertionError::new).withdraw());
        int before = tokenVersion();

        service.revokeAllSessions(userId);

        assertThat(tokenVersion()).isEqualTo(before);
        verifyNoInteractions(refreshTokenRepository);
    }
}
