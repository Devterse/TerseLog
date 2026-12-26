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
 * 로그인 잠금 키용 id 전용 조회(findIdByEmail)를 실제 MariaDB로 확인한다. 테스트 트랜잭션은 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class UserRepositoryDbTest {

    @Autowired EntityManager em;
    @Autowired UserRepository userRepository;

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        em.flush();
        return user;
    }

    @Test
    @DisplayName("findIdByEmail은 있는 회원의 id를 돌려준다")
    void findIdByEmail_existing() {
        User user = newUser();
        em.clear();

        assertThat(userRepository.findIdByEmail(user.getEmail()))
                .map(UserRepository.UserIdOnly::getId).contains(user.getId());
    }

    @Test
    @DisplayName("이메일은 대소문자가 달라도 같은 회원을 찾는다(가입 때와 다르게 입력해도 로그인된다)")
    void findByEmail_ignoresCase() {
        User user = newUser();
        em.clear();
        String upper = user.getEmail().toUpperCase();

        assertThat(userRepository.findIdByEmail(upper)).map(UserRepository.UserIdOnly::getId).contains(user.getId());
        assertThat(userRepository.findByEmail(upper)).map(User::getId).contains(user.getId());
        assertThat(userRepository.existsByEmail(upper)).isTrue();
    }

    @Test
    @DisplayName("findIdByEmail은 없는 이메일이면 빈 값이다")
    void findIdByEmail_missing() {
        assertThat(userRepository.findIdByEmail("nobody_" + UUID.randomUUID().toString().substring(0, 8))).isEmpty();
    }

    @Test
    @DisplayName("findIdByEmail은 탈퇴한 회원을 익명화된 값(deleted-{id})으로 찾고 원래 이메일로는 찾지 못한다")
    void findIdByEmail_withdrawn() {
        User user = newUser();
        String originalEmail = user.getEmail();
        user.withdraw();
        em.flush();
        em.clear();

        assertThat(userRepository.findIdByEmail("deleted-" + user.getId()))
                .map(UserRepository.UserIdOnly::getId).contains(user.getId());
        assertThat(userRepository.findIdByEmail(originalEmail)).isEmpty();
    }
}
