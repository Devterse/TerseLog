package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserAdminRevokedEvent;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.support.TestAuth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** 역할 변경(changeRole)과 마지막 관리자 탈퇴 방지(deleteUser)의 분기를 Mockito로 확인한다. */
@ExtendWith(MockitoExtension.class)
class UserRoleServiceTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock ApplicationEventPublisher eventPublisher;
    @Spy TransactionOperations transaction = TransactionOperations.withoutTransaction();
    @InjectMocks UserService userService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User user(long id, Role role) {
        User u = User.builder().username("user" + id).email("u" + id + "@t.com").nickname("nick" + id).password("enc")
                .roles(Set.of(role)).build();
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    private void stubLockedAdminIds(Long... ids) {
        List<UserRepository.UserIdOnly> list = java.util.Arrays.stream(ids).map(id -> {
            UserRepository.UserIdOnly only = mock(UserRepository.UserIdOnly.class);
            given(only.getId()).willReturn(id);
            return only;
        }).toList();
        given(userRepository.findAllByRolesContainingAndDeletedFalse(Role.ADMIN)).willReturn(list);
    }

    private void stubLock(User... locked) {
        given(userRepository.findAllByIdForUpdate(anyCollection())).willReturn(List.of(locked));
    }

    private void assertCode(Runnable r, Class<? extends CustomException> type, Object code) {
        assertThatThrownBy(r::run).isInstanceOf(type)
                .isInstanceOfSatisfying(CustomException.class, e -> assertThat(e.getCodeData()).isEqualTo(code));
    }

    // ---------- changeRole ----------

    @Test
    @DisplayName("자기 자신의 역할은 락을 잡기 전에 403(u015)으로 거부한다")
    void changeRole_self() {
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.changeRole(1L, Role.USER), CustomException.class, UserCode.USER_ROLE_SELF_CHANGE);
        assertThat(UserCode.USER_ROLE_SELF_CHANGE.getHttpStatus().value()).isEqualTo(403);
        verifyNoInteractions(userRepository, eventPublisher);
    }

    @Test
    @DisplayName("락을 잡은 뒤 호출자가 관리자가 아니면 403(a013)이고 대상은 바뀌지 않는다")
    void changeRole_actorNotAdminAfterLock() {
        User actor = user(1L, Role.USER);   // 토큰은 ADMIN이었지만 DB에서는 이미 회수됨
        User target = user(2L, Role.ADMIN);
        stubLockedAdminIds(2L);
        stubLock(actor, target);
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.changeRole(2L, Role.USER), CustomException.class, SecurityCode.ACCESS_DENIED);
        assertThat(target.getRole()).isEqualTo(Role.ADMIN);
        assertThat(target.getTokenVersion()).isZero();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("호출자가 락 뒤 탈퇴 상태이거나 잠금 목록에 없으면 403(a013)이다")
    void changeRole_actorWithdrawnOrMissing() {
        User actor = user(1L, Role.ADMIN);
        actor.withdraw();
        User target = user(2L, Role.USER);
        stubLockedAdminIds();
        stubLock(actor, target);
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.changeRole(2L, Role.ADMIN), CustomException.class, SecurityCode.ACCESS_DENIED);
        assertThat(target.getRole()).isEqualTo(Role.USER);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("대상이 없으면 404(u003)")
    void changeRole_targetMissing() {
        stubLockedAdminIds(1L);
        stubLock(user(1L, Role.ADMIN));
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.changeRole(2L, Role.USER), CustomException.class, UserCode.USER_NOT_FOUND);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("대상이 탈퇴한 회원이면 404(u003)")
    void changeRole_targetWithdrawn() {
        User target = user(2L, Role.USER);
        target.withdraw();
        stubLockedAdminIds(1L);
        stubLock(user(1L, Role.ADMIN), target);
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.changeRole(2L, Role.ADMIN), CustomException.class, UserCode.USER_NOT_FOUND);
        assertThat(target.isAdmin()).isFalse();
    }

    @Test
    @DisplayName("같은 역할이면 변경·flush·이벤트 없이 끝난다(멱등)")
    void changeRole_sameRole_idempotent() {
        User actor = user(1L, Role.ADMIN);
        User admin = user(2L, Role.ADMIN);
        User member = user(3L, Role.USER);
        stubLockedAdminIds(1L, 2L);
        stubLock(actor, admin, member);
        TestAuth.login(1L, Role.ADMIN);

        userService.changeRole(2L, Role.ADMIN);
        userService.changeRole(3L, Role.USER);

        assertThat(admin.getTokenVersion()).isZero();
        assertThat(member.getTokenVersion()).isZero();
        verify(userRepository, never()).flush();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("회수(ADMIN->USER)는 역할을 바꾸고 tokenVersion을 올리며 회수 이벤트를 발행하고 flush한다")
    void changeRole_revoke() {
        User actor = user(1L, Role.ADMIN);
        User target = user(2L, Role.ADMIN);
        stubLockedAdminIds(1L, 2L);
        stubLock(actor, target);
        TestAuth.login(1L, Role.ADMIN);

        userService.changeRole(2L, Role.USER);

        assertThat(target.getRole()).isEqualTo(Role.USER);
        assertThat(target.getTokenVersion()).isEqualTo(1);
        assertThat(actor.getRole()).isEqualTo(Role.ADMIN);
        InOrder order = inOrder(eventPublisher, userRepository);
        order.verify(eventPublisher).publishEvent(new UserAdminRevokedEvent(2L));
        order.verify(userRepository).flush();
    }

    @Test
    @DisplayName("부여(USER->ADMIN)는 역할만 바꾸고 tokenVersion·이벤트는 없다")
    void changeRole_grant() {
        User actor = user(1L, Role.ADMIN);
        User target = user(2L, Role.USER);
        stubLockedAdminIds(1L);
        stubLock(actor, target);
        TestAuth.login(1L, Role.ADMIN);

        userService.changeRole(2L, Role.ADMIN);

        assertThat(target.getRole()).isEqualTo(Role.ADMIN);
        assertThat(target.getTokenVersion()).isZero();
        verify(userRepository).flush();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("잠금 대상은 활성 관리자 전체 + 대상 + 호출자이고, 락 조회는 한 번만 한다")
    @SuppressWarnings("unchecked")
    void changeRole_locksAdminsTargetAndActor() {
        stubLockedAdminIds(5L, 1L);
        stubLock(user(1L, Role.ADMIN), user(2L, Role.USER), user(5L, Role.ADMIN));
        TestAuth.login(1L, Role.ADMIN);

        userService.changeRole(2L, Role.ADMIN);

        ArgumentCaptor<Collection<Long>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(userRepository).findAllByIdForUpdate(captor.capture());
        assertThat(captor.getValue()).containsExactlyInAnyOrder(1L, 2L, 5L);
    }

    // ---------- deleteUser: 마지막 관리자 ----------

    @Test
    @DisplayName("마지막 관리자가 본인을 탈퇴하면 409(u016)이고 이벤트도 변경도 없다")
    void deleteUser_lastAdmin_self() {
        User admin = user(1L, Role.ADMIN);
        stubLockedAdminIds(1L);
        stubLock(admin);
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.deleteUser(1L), CustomException.class, UserCode.USER_LAST_ADMIN);
        assertThat(UserCode.USER_LAST_ADMIN.getHttpStatus().value()).isEqualTo(409);
        assertThat(admin.isDeleted()).isFalse();
        assertThat(admin.getTokenVersion()).isZero();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("호출자가 락 뒤 비관리자면 마지막 관리자 판정보다 먼저 403(a013)이다(대상 관리자는 그대로)")
    void deleteUser_actorRevoked_forbiddenBeforeLastAdmin() {
        User actor = user(9L, Role.USER);   // 토큰은 ADMIN이었지만 DB에서는 이미 회수됨
        User admin = user(1L, Role.ADMIN);
        stubLockedAdminIds(1L);
        stubLock(admin, actor);
        TestAuth.login(9L, Role.ADMIN);

        assertCode(() -> userService.deleteUser(1L), CustomException.class, SecurityCode.ACCESS_DENIED);
        assertThat(admin.isDeleted()).isFalse();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("관리자가 둘이면 관리자 한 명은 본인을 탈퇴할 수 있다")
    void deleteUser_twoAdmins_selfOk() {
        User a = user(1L, Role.ADMIN);
        User b = user(2L, Role.ADMIN);
        stubLockedAdminIds(1L, 2L);
        stubLock(a, b);
        TestAuth.login(1L, Role.ADMIN);

        userService.deleteUser(1L);

        assertThat(a.isDeleted()).isTrue();
        assertThat(b.isDeleted()).isFalse();
        verify(eventPublisher).publishEvent(new UserWithdrawnEvent(1L));
    }

    @Test
    @DisplayName("관리자가 다른 관리자를 탈퇴시킬 때 호출자 관리자가 남으면 성공한다")
    void deleteUser_adminDeletesOtherAdmin() {
        User a = user(1L, Role.ADMIN);
        User b = user(2L, Role.ADMIN);
        stubLockedAdminIds(1L, 2L);
        stubLock(a, b);
        TestAuth.login(1L, Role.ADMIN);

        userService.deleteUser(2L);

        assertThat(b.isDeleted()).isTrue();
        verify(eventPublisher).publishEvent(new UserWithdrawnEvent(2L));
    }

    @Test
    @DisplayName("일반 회원 탈퇴는 관리자 수와 무관하게 성공한다")
    void deleteUser_member_ok() {
        User member = user(3L, Role.USER);
        stubLockedAdminIds(1L);
        stubLock(user(1L, Role.ADMIN), member);
        TestAuth.login(3L, Role.USER);

        userService.deleteUser(3L);

        assertThat(member.isDeleted()).isTrue();
    }

    @Test
    @DisplayName("이미 탈퇴한 관리자는 활성 관리자 수에 세지 않는다")
    void deleteUser_withdrawnAdminNotCounted() {
        User a = user(1L, Role.ADMIN);
        User b = user(2L, Role.ADMIN);
        b.withdraw();
        stubLockedAdminIds(1L);
        stubLock(a, b);
        TestAuth.login(1L, Role.ADMIN);

        assertCode(() -> userService.deleteUser(1L), CustomException.class, UserCode.USER_LAST_ADMIN);
    }

    @Test
    @DisplayName("권한이 없으면(타인) 락 조회도 하지 않고 403이다")
    void deleteUser_forbidden_noLock() {
        TestAuth.login(2L, Role.USER);

        assertCode(() -> userService.deleteUser(1L), CustomException.class, SecurityCode.ACCESS_DENIED);
        verifyNoInteractions(userRepository, eventPublisher);
        verifyNoMoreInteractions(userRepository);
    }
}
