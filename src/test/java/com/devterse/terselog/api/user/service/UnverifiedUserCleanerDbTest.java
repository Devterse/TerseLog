package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionOperations;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 미인증 회원 정리를 실제 MariaDB로 확인한다(전체 컨텍스트, 테스트 전용 MariaDB·Redis 필요).
 * 정리 작업이 회원마다 자기 트랜잭션을 쓰므로 테스트 트랜잭션을 걸지 않고, 만든 회원은 끝나고 지운다.
 * 보존 기간은 기본값 7일이고, 가입 시각(create_at)은 SQL로 직접 옮긴다.
 */
@SpringBootTest
class UnverifiedUserCleanerDbTest {

    @Autowired UnverifiedUserCleaner cleaner;
    @Autowired UserRepository userRepository;
    @Autowired TransactionOperations transaction;
    @Autowired JdbcTemplate jdbcTemplate;

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long id : created) {
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", id);
            jdbcTemplate.update("DELETE FROM tb_user WHERE id = ?", id);
        }
    }

    @Test
    @DisplayName("가입 뒤 보존 기간이 지나도록 인증하지 않은 회원은 역할 행과 함께 지운다")
    void abandonedUnverified_isDeleted() {
        Long id = saveUser(false, 8);

        cleaner.cleanUp();

        assertThat(userRepository.existsById(id)).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM user_roles WHERE user_id = ?", Integer.class, id)).isZero();
    }

    @Test
    @DisplayName("보존 기간이 지나지 않은 미인증 회원은 지우지 않는다")
    void recentUnverified_isKept() {
        Long id = saveUser(false, 6);

        cleaner.cleanUp();

        assertThat(userRepository.existsById(id)).isTrue();
    }

    @Test
    @DisplayName("인증한 회원은 오래돼도 지우지 않는다")
    void verified_isKept() {
        Long id = saveUser(true, 30);

        cleaner.cleanUp();

        assertThat(userRepository.existsById(id)).isTrue();
    }

    @Test
    @DisplayName("인증한 뒤 이메일을 바꿔 미인증이 된 회원(글이 있을 수 있음)은 지우지 않는다")
    void verifiedThenEmailChanged_isKept() {
        Long id = saveUser(false, 30);
        transaction.executeWithoutResult(s -> userRepository.findById(id).orElseThrow().verifyEmail());
        transaction.executeWithoutResult(s -> {
            User user = userRepository.findById(id).orElseThrow();
            user.changeAccount(user.getUsername(), "changed-" + user.getEmail());
        });
        assertThat(userRepository.findById(id).orElseThrow().isEmailVerified()).isFalse();

        cleaner.cleanUp();

        assertThat(userRepository.existsById(id)).isTrue();
    }

    @Test
    @DisplayName("읽은 뒤 다른 트랜잭션이 인증하면 삭제는 낙관적 락 충돌로 실패한다(동시 인증 보호의 전제)")
    void staleDelete_failsWithOptimisticLock() {
        Long id = saveUser(false, 30);
        User stale = userRepository.findById(id).orElseThrow();
        transaction.executeWithoutResult(s -> userRepository.findById(id).orElseThrow().verifyEmail());

        assertThatThrownBy(() -> transaction.executeWithoutResult(s -> userRepository.delete(stale)))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(userRepository.existsById(id)).isTrue();
    }

    private Long saveUser(boolean verified, int daysAgo) {
        String u = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Long id = userRepository.save(User.builder().username("c" + u).email(u + "@t.com").nickname("n" + u)
                .password("pw").roles(Set.of(Role.USER)).emailVerified(verified).build()).getId();
        created.add(id);
        jdbcTemplate.update("UPDATE tb_user SET create_at = ? WHERE id = ?",
                Timestamp.valueOf(UtcTime.now().minusDays(daysAgo)), id);
        return id;
    }
}
