package com.devterse.terselog.api.user.repository;

import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 로그인 잠금 키용 id 전용 조회(findIdByUsername)를 실제 MariaDB로 확인한다. 테스트 트랜잭션은 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class UserRepositoryDbTest {

    @Autowired EntityManager em;
    @Autowired UserRepository userRepository;

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = em.merge(User.builder().username("t" + u).email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        em.flush();
        return user;
    }

    @Test
    @DisplayName("findIdByUsername은 있는 회원의 id를 돌려준다")
    void findIdByUsername_existing() {
        User user = newUser();
        em.clear();

        assertThat(userRepository.findIdByUsername(user.getUsername()))
                .map(UserRepository.UserIdOnly::getId).contains(user.getId());
    }

    @Test
    @DisplayName("findIdByUsername은 없는 아이디면 빈 값이다")
    void findIdByUsername_missing() {
        assertThat(userRepository.findIdByUsername("nobody_" + UUID.randomUUID().toString().substring(0, 8))).isEmpty();
    }

    @Test
    @DisplayName("findIdByUsername은 탈퇴한 회원을 익명화된 아이디(deleted-{id})로 찾고 원래 아이디로는 찾지 못한다")
    void findIdByUsername_withdrawn() {
        User user = newUser();
        String originalUsername = user.getUsername();
        user.withdraw();
        em.flush();
        em.clear();

        assertThat(userRepository.findIdByUsername("deleted-" + user.getId()))
                .map(UserRepository.UserIdOnly::getId).contains(user.getId());
        assertThat(userRepository.findIdByUsername(originalUsername)).isEmpty();
    }
}
