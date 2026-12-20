package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.devterse.terselog.api.user.entity.QUser.user;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * findAllByIdForUpdate(QueryDSL setLockMode)가 id 오름차순으로 반환하고 실제 배타 락(FOR UPDATE)을 잡는지 확인한다.
 * 별도 연결이 필요하므로 테스트 트랜잭션을 끄고 데이터는 @AfterEach에서 지운다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class UserRowLockDbTest {

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired TransactionTemplate tx;
    @Autowired UserRepository userRepository;

    Long id1;
    Long id2;
    Long id3;

    private Long persistUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = User.builder().username("l" + u).email(u + "@l.com").nickname("l" + u).password("pw").roles(Set.of(Role.USER)).build();
        em.persist(user);
        return user.getId();
    }

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            id1 = persistUser();
            id2 = persistUser();
            id3 = persistUser();
            em.flush();
            em.find(User.class, id2).withdraw();
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> query.delete(user).where(user.id.in(id1, id2, id3)).execute());
    }

    private boolean otherConnectionIsBlocked(Long id) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            return pool.submit(() -> {
                try {
                    // 네이티브 유지: 검증 대상(QueryDSL setLockMode)과 독립된 고정 SQL로 다른 연결의 행 락을 직접 확인하려고 네이티브로 둔다
                    tx.executeWithoutResult(s -> em.createNativeQuery("select id from tb_user where id = :id for update nowait")
                            .setParameter("id", id).getResultList());
                    return false;
                } catch (RuntimeException e) {
                    return true;
                }
            }).get();
        } finally {
            pool.shutdown();
        }
    }

    @Test
    @DisplayName("id 오름차순으로 돌려주고 탈퇴 회원은 포함, 없는 id는 제외한다")
    void ordersByIdAndIncludesWithdrawn() {
        tx.executeWithoutResult(s -> {
            List<User> found = userRepository.findAllByIdForUpdate(List.of(id3, -1L, id1, id2));
            assertThat(found).extracting(User::getId).containsExactly(id1, id2, id3);
            assertThat(found.get(1).isDeleted()).isTrue();
        });
    }

    @Test
    @DisplayName("락 없는 대조군: 락을 잡지 않으면 다른 연결이 바로 잡는다")
    void controlWithoutLock() throws Exception {
        assertThat(otherConnectionIsBlocked(id1)).isFalse();
    }

    @Test
    @DisplayName("조회한 모든 행을 배타 락으로 잡고, 커밋 뒤에는 풀린다")
    void locksAllRowsUntilCommit() throws Exception {
        boolean[] blocked = new boolean[3];
        tx.executeWithoutResult(s -> {
            userRepository.findAllByIdForUpdate(List.of(id1, id2, id3));
            try {
                blocked[0] = otherConnectionIsBlocked(id1);
                blocked[1] = otherConnectionIsBlocked(id2);
                blocked[2] = otherConnectionIsBlocked(id3);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(blocked).as("락을 잡은 동안 3행 모두 다른 연결의 FOR UPDATE NOWAIT가 실패해야 한다").containsOnly(true);
        assertThat(otherConnectionIsBlocked(id1)).as("커밋 후 해제(대조군)").isFalse();
        assertThat(otherConnectionIsBlocked(id3)).isFalse();
    }
}
