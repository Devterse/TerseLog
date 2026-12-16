package com.devterse.terselog.api.user.entity;

import com.devterse.terselog.api.user.constants.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserRoleTest {

    private User user(Set<Role> roles) {
        return User.builder().username("user1").email("u@t.com").nickname("nick").password("enc").roles(roles).build();
    }

    @Test
    @DisplayName("관리자를 USER로 회수하면 역할이 {USER}가 되고 tokenVersion이 1 오른다")
    void changeRole_revoke_increasesTokenVersion() {
        User u = user(Set.of(Role.ADMIN));

        u.changeRole(Role.USER);

        assertThat(u.getRoles()).containsExactly(Role.USER);
        assertThat(u.getRole()).isEqualTo(Role.USER);
        assertThat(u.isAdmin()).isFalse();
        assertThat(u.getTokenVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("USER에게 ADMIN을 부여하면 역할이 {ADMIN}이 되고 tokenVersion은 그대로다")
    void changeRole_grant_keepsTokenVersion() {
        User u = user(Set.of(Role.USER));

        u.changeRole(Role.ADMIN);

        assertThat(u.getRoles()).containsExactly(Role.ADMIN);
        assertThat(u.isAdmin()).isTrue();
        assertThat(u.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("같은 역할로 바꿔도 tokenVersion은 오르지 않는다")
    void changeRole_sameRole_noVersionChange() {
        User admin = user(Set.of(Role.ADMIN));
        admin.changeRole(Role.ADMIN);
        User member = user(Set.of(Role.USER));
        member.changeRole(Role.USER);

        assertThat(admin.getTokenVersion()).isZero();
        assertThat(member.getTokenVersion()).isZero();
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(member.getRole()).isEqualTo(Role.USER);
    }

    @Test
    @DisplayName("{USER, ADMIN}은 ADMIN으로 보고, 회수하면 {USER}로 정리되며 버전이 오른다")
    void mixedRoles_areAdmin_andRevokeCleansUp() {
        User u = user(new HashSet<>(Set.of(Role.USER, Role.ADMIN)));

        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
        assertThat(u.isAdmin()).isTrue();
        u.changeRole(Role.USER);

        assertThat(u.getRoles()).containsExactly(Role.USER);
        assertThat(u.getTokenVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("빈 역할 집합은 USER로 보고 관리자가 아니다. 부여해도 버전은 오르지 않는다")
    void emptyRoles_areUser() {
        User u = user(Set.of());

        assertThat(u.getRole()).isEqualTo(Role.USER);
        assertThat(u.isAdmin()).isFalse();
        u.changeRole(Role.ADMIN);
        assertThat(u.getTokenVersion()).isZero();
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("roles가 null이면 빈 집합으로 만들고, 불변 Set으로 만들어도 changeRole의 clear가 성공한다")
    void builder_copiesToMutableSet() {
        assertThat(user(null).getRoles()).isEmpty();
        for (Set<Role> immutable : java.util.List.of(Set.of(Role.ADMIN), java.util.Collections.singleton(Role.ADMIN),
                java.util.Collections.unmodifiableSet(new HashSet<>(Set.of(Role.ADMIN))))) {
            User u = user(immutable);
            u.changeRole(Role.USER);
            assertThat(u.getRoles()).containsExactly(Role.USER);
        }
    }

    @Test
    @DisplayName("빌더에 넘긴 Set을 나중에 바꿔도 회원의 역할은 영향받지 않는다(복사)")
    void builder_defensiveCopy() {
        Set<Role> source = new HashSet<>(Set.of(Role.USER));
        User u = user(source);

        source.add(Role.ADMIN);

        assertThat(u.isAdmin()).isFalse();
    }

    @Test
    @DisplayName("changeRole(null)은 NullPointerException이고 역할은 바뀌지 않는다")
    void changeRole_null() {
        User u = user(Set.of(Role.ADMIN));

        assertThatThrownBy(() -> u.changeRole(null)).isInstanceOf(NullPointerException.class);
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
        assertThat(u.getTokenVersion()).isZero();
    }
}
