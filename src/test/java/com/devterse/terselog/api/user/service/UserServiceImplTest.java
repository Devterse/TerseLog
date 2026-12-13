package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository;
import com.devterse.terselog.api.auth.repository.LoginAttemptRepository.AttemptResult;
import com.devterse.terselog.api.auth.service.SessionRevocationService;
import com.devterse.terselog.api.auth.security.TestAuth;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.dto.request.ChangePassword;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock UserRepository userRepository;
    @Mock ChatMemberRepository chatMemberRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock LoginAttemptRepository loginAttemptRepository;
    @Mock SessionRevocationService sessionRevocationService;
    @InjectMocks UserServiceImpl userService;

    User user;

    @BeforeEach
    void setUp() {
        user = User.builder().username("a").email("a@a.com").nickname("nick").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        // 시도 한도 안(기본)으로 둔다. 잠금 시나리오는 각 테스트에서 다시 stub한다
        org.mockito.Mockito.lenient().when(loginAttemptRepository.attempt(anyString())).thenReturn(AttemptResult.ALLOWED);
        TransactionSynchronizationManager.initSynchronization();
        // 기본은 잠기지 않은 상태(개별 테스트가 필요하면 다시 stub)
        org.mockito.Mockito.lenient().when(loginAttemptRepository.tryAttempt(any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.clearSynchronization();
    }

    private UserEdit edit() {
        return UserEdit.builder().username("new").email("new@a.com").nickname("newnick").build();
    }

    private void assertDenied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AuthException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.ACCESS_DENIED));
    }

    @Test
    @DisplayName("본인이 탈퇴하면 행은 남기고 익명화하며 채팅방에서 나가고, 커밋 후 Refresh Token을 모두 삭제한다")
    void deleteUser_self() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        // when
        userService.deleteUser(1L);

        // then
        assertThat(user.isDeleted()).isTrue();
        assertThat(user.getUsername()).isEqualTo("deleted-1");
        assertThat(user.getEmail()).isEqualTo("deleted-1");
        assertThat(user.getNickname()).isEqualTo("deleted-1");
        assertThat(user.getPassword()).isEmpty();
        assertThat(user.getTokenVersion()).isEqualTo(1);
        assertThat(user.getDisplayName()).isEqualTo(User.WITHDRAWN_DISPLAY_NAME);
        verify(chatMemberRepository).deactivateAllByUserId(eq(1L), any());
        verify(userRepository, never()).delete(any());
        // 커밋 후 일괄 삭제 등록은 SessionRevocationService가 맡는다(커밋·롤백 동작은 SessionRevocationServiceTest)
        verify(sessionRevocationService).deleteRefreshTokensAfterCommit(1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"username", "email"})
    @DisplayName("다른 회원이 쓰는 username/email로 수정하면 duplicate이고 자기 id는 제외하고 검사한다")
    void editUser_duplicate(String field) {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        if (field.equals("username")) given(userRepository.existsByUsernameAndIdNot("new", 1L)).willReturn(true);
        else given(userRepository.existsByEmailAndIdNot("new@a.com", 1L)).willReturn(true);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.editUser(1L, edit())).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NAME_DUPLICATE));
        assertThat(user.getUsername()).isEqualTo("a");
    }

    @Test
    @DisplayName("ADMIN은 타인을 탈퇴 처리할 수 있다")
    void deleteUser_admin() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        // when
        userService.deleteUser(1L);

        // then
        assertThat(user.isDeleted()).isTrue();
        verify(chatMemberRepository).deactivateAllByUserId(eq(1L), any());
    }

    @Test
    @DisplayName("타인이 삭제하면 accessDenied")
    void deleteUser_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.deleteUser(1L));
        verify(userRepository, never()).findById(any());
        verifyNoExistsChecks();
        verify(userRepository, never()).delete(any());
    }

    @Test
    @DisplayName("회원이 없으면 USER_NOT_FOUND")
    void deleteUser_notFound() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.deleteUser(1L))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NOT_FOUND));
        verifyNoExistsChecks();
        verify(userRepository, never()).delete(any());
    }


    @Test
    @DisplayName("글·댓글이 있어도 탈퇴할 수 있다(작성자는 \"탈퇴한 회원\"으로 보인다)")
    void deleteUser_withActivity() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        // when, then
        org.assertj.core.api.Assertions.assertThatCode(() -> userService.deleteUser(1L)).doesNotThrowAnyException();
        assertThat(user.isDeleted()).isTrue();
    }

    private void verifyNoExistsChecks() {
        verifyNoInteractions(chatMemberRepository);
    }

    @Test
    @DisplayName("다른 회원이 쓰는 닉네임으로 수정하면 USER_NICKNAME_DUPLICATE이고 바뀌지 않는다")
    void editUser_nicknameDuplicate() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(userRepository.existsByNicknameAndIdNot("newnick", 1L)).willReturn(true);
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> userService.editUser(1L, edit())).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NICKNAME_DUPLICATE));
        assertThat(user.getNickname()).isEqualTo("nick");
    }

    @Test
    @DisplayName("이미 쓰는 닉네임으로 가입하면 USER_NICKNAME_DUPLICATE이고 저장하지 않는다")
    void join_nicknameDuplicate() {
        // given
        given(userRepository.existsByNickname("nick")).willReturn(true);
        com.devterse.terselog.api.user.dto.request.UserJoin join = com.devterse.terselog.api.user.dto.request.UserJoin.builder()
                .username("newuser").email("n@a.com").nickname("nick").password("password1").build();

        // when, then
        assertThatThrownBy(() -> userService.join(join)).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NICKNAME_DUPLICATE));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("본인은 회원 정보를 수정할 수 있다")
    void editUser_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.editUser(1L, edit());

        assertThat(user.getUsername()).isEqualTo("new");
        assertThat(user.getEmail()).isEqualTo("new@a.com");
        assertThat(user.getNickname()).isEqualTo("newnick");
    }

    @Test
    @DisplayName("ADMIN은 타인 정보를 수정할 수 있다")
    void editUser_admin() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        userService.editUser(1L, edit());

        assertThat(user.getUsername()).isEqualTo("new");
    }

    @Test
    @DisplayName("타인이 수정하면 accessDenied")
    void editUser_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.editUser(1L, edit()));
        assertThat(user.getUsername()).isEqualTo("a");
    }

    @Test
    @DisplayName("ADMIN이라도 타인의 비밀번호는 변경할 수 없다")
    void changePassword_adminOther() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("new").build()));
        assertThat(user.getPassword()).isEqualTo("enc");
    }

    @Test
    @DisplayName("본인은 비밀번호를 변경할 수 있다")
    void changePassword_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("new").build());

        assertThat(user.getPassword()).isEqualTo("enc2");
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 해당 회원의 Refresh Token을 모두 삭제한다")
    void changePassword_revokesRefreshTokens() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("newpassword").build());

        verify(sessionRevocationService).deleteRefreshTokensAfterCommit(1L);
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 tokenVersion이 1 증가한다")
    void changePassword_increasesTokenVersion() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);
        int before = user.getTokenVersion();

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("newpassword").build());

        assertThat(user.getTokenVersion()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 tokenVersion이 증가하지 않는다")
    void changePassword_wrongCurrent_noVersionIncrease() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);
        int before = user.getTokenVersion();

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOf(UserException.class);

        assertThat(user.getTokenVersion()).isEqualTo(before);
    }

    @Test
    @DisplayName("타인이 비밀번호를 변경하려 하면 tokenVersion이 증가하지 않는다")
    void changePassword_forbidden_noVersionIncrease() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()));

        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 Refresh Token을 삭제하지 않는다")
    void changePassword_wrongCurrent_noRevoke() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));
        assertThat(user.getPassword()).isEqualTo("enc");
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인(ADMIN 포함)이 비밀번호를 변경하려 하면 Refresh Token을 삭제하지 않는다")
    void changePassword_forbidden_noRevoke() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()));
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("회원 삭제가 권한 때문에 거부되면 Refresh Token을 삭제하지 않는다")
    void deleteUser_forbidden_noRevoke() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.deleteUser(1L));
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("회원이 없거나 이미 탈퇴해 실패하면 Refresh Token을 삭제하지 않는다")
    void deleteUser_failure_noRevoke() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> userService.deleteUser(1L)).isInstanceOf(UserException.class);
        verifyNoInteractions(sessionRevocationService, chatMemberRepository);
    }

    @Test
    @DisplayName("본인은 회원 정보를 조회할 수 있다")
    void getUserById_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        assertThat(userService.getUserById(1L).getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("ADMIN은 타인 정보를 조회할 수 있다")
    void getUserById_admin() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        assertThat(userService.getUserById(1L)).isNotNull();
    }

    @Test
    @DisplayName("타인이 조회하면 accessDenied(a013)이고 조회 쿼리는 호출되지 않는다")
    void getUserById_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.getUserById(1L));
        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("타인이 존재하지 않는 id를 조회해도 404가 아닌 403이다(존재 여부 비노출)")
    void getUserById_forbidden_beforeNotFound() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.getUserById(12345L));
        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("비밀번호 변경은 비교 전에 시도를 먼저 세고, 성공하면 같은 키로 초기화한다")
    void changePassword_countsBeforeCompare_resetsOnSuccess() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(LoginAttemptRepository.passwordChangeKey(1L))).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        // when
        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("newpassword").build());

        // then
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(loginAttemptRepository, passwordEncoder);
        order.verify(loginAttemptRepository).attempt(LoginAttemptRepository.passwordChangeKey(1L));
        order.verify(passwordEncoder).matches("old", "enc");
        order.verify(loginAttemptRepository).reset(LoginAttemptRepository.passwordChangeKey(1L));
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 초기화하지 않아 시도 횟수가 유지된다")
    void changePassword_wrongCurrent_noReset() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(LoginAttemptRepository.passwordChangeKey(1L))).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));

        verify(loginAttemptRepository, never()).reset(any());
    }

    @Test
    @DisplayName("한도를 처음 넘는 시도(LOCKED_NOW)는 비교 없이 429(u013)이고 모든 세션을 무효화한다. 비밀번호·tokenVersion은 그대로다")
    void changePassword_lockedNow_revokesSessions() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(LoginAttemptRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED_NOW);
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED);
                    assertThat(e.getCodeData().getCode()).isEqualTo("u013");
                    assertThat(e.getCodeData().getHttpStatus()).isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
                });
        verify(sessionRevocationService).revokeAllSessions(1L);
        verifyNoInteractions(passwordEncoder);
        verify(loginAttemptRepository, never()).reset(any());
        assertThat(user.getPassword()).isEqualTo("enc");
        assertThat(user.getTokenVersion()).isZero();
        // 일괄 삭제는 SessionRevocationService.revokeAllSessions가 자기 트랜잭션 커밋 후에 하므로 이 서비스는 따로 등록하지 않는다
        verify(sessionRevocationService, never()).deleteRefreshTokensAfterCommit(any());
    }

    @Test
    @DisplayName("이미 잠긴 뒤의 시도(LOCKED)는 429(u013)이고 세션 무효화를 반복하지 않는다")
    void changePassword_locked_noRevoke() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(LoginAttemptRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED));

        verifyNoInteractions(sessionRevocationService, passwordEncoder);
        verify(loginAttemptRepository, never()).reset(any());
        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("세션 무효화가 실패해도(예외) 응답은 429(u013)이다")
    void changePassword_lockedNow_revokeFails_still429() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(LoginAttemptRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED_NOW);
        org.mockito.Mockito.doThrow(new org.springframework.dao.OptimisticLockingFailureException("conflict"))
                .when(sessionRevocationService).revokeAllSessions(1L);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED));
        verify(sessionRevocationService).revokeAllSessions(1L);
    }

    @Test
    @DisplayName("한도 안(ALLOWED)의 틀린 비밀번호는 세션을 무효화하지 않는다")
    void changePassword_allowed_noSessionRevoke() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOf(UserException.class);

        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인이 변경하려 하면 시도 횟수를 세지 않는다")
    void changePassword_forbidden_noAttemptCount() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()));

        verifyNoInteractions(loginAttemptRepository);
    }
}
