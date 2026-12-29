package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.constant.ResponseCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.dto.request.UserWithdraw;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository.AttemptResult;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.api.user.service.UserService;
import com.devterse.terselog.support.TestAuth;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

// 비밀번호·계정 변경(CredentialService). UserService에서 auth로 옮기면서 테스트도 함께 옮겼다
@ExtendWith(MockitoExtension.class)
class CredentialServiceTest {

    static final String IP = "203.0.113.1";
    static final String ATTEMPT_KEY = AttemptLimitRepository.passwordChangeKey(1L);

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AttemptLimitRepository attemptLimitRepository;
    @Mock SessionRevocationService sessionRevocationService;
    @Mock EmailVerificationService emailVerificationService;
    @Mock UserService userService;
    @Spy TransactionOperations transaction = TransactionOperations.withoutTransaction();
    @InjectMocks CredentialService credentialService;

    User user;

    @BeforeEach
    void setUp() {
        user = createUser(1L, "a@a.com", "nick", "enc", Role.USER);
        // 시도 한도 안(기본)으로 둔다. 잠금 시나리오는 각 테스트에서 다시 stub한다
        lenient().when(attemptLimitRepository.attempt(anyString())).thenReturn(AttemptResult.ALLOWED);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static User createUser(Long id, String email, String nickname, String password, Role role) {
        User created = User.builder().email(email).nickname(nickname).password(password).roles(Set.of(role)).build();
        ReflectionTestUtils.setField(created, "id", id);
        return created;
    }

    private static User admin99() {
        return createUser(99L, "ad@a.com", "admin", "adminEnc", Role.ADMIN);
    }

    // 비밀번호 확인(version null인 user) 뒤 다른 변경이 반영된 같은 회원
    private static User userChangedAfterCheck() {
        User changed = createUser(1L, "a@a.com", "nick", "enc", Role.USER);
        ReflectionTestUtils.setField(changed, "version", 1L);
        return changed;
    }

    // 본인(user)으로 로그인하고, 조회하면 user가 나오게 한다
    private void loginAsUser() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);
    }

    private static PasswordChange passwordChange(String currentPassword, String newPassword) {
        return PasswordChange.builder().currentPassword(currentPassword).newPassword(newPassword).build();
    }

    private static AccountChange account(String currentPassword) {
        return AccountChange.builder().currentPassword(currentPassword).email("new@a.com").build();
    }

    private static UserWithdraw withdrawRequest(String currentPassword) {
        return UserWithdraw.builder().currentPassword(currentPassword).build();
    }

    private static void assertUserError(UserCode code, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(code));
    }

    private void assertDenied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AuthException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(SecurityCode.ACCESS_DENIED));
    }

    @Test
    @DisplayName("ADMIN이라도 타인의 비밀번호는 변경할 수 없다")
    void changePassword_adminOther() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L, passwordChange("old", "new")));
        assertThat(user.getPassword()).isEqualTo("enc");
    }

    @Test
    @DisplayName("본인은 비밀번호를 변경할 수 있다")
    void changePassword_self() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");

        credentialService.changePassword(1L, passwordChange("old", "new"));

        assertThat(user.getPassword()).isEqualTo("enc2");
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 해당 회원의 Refresh Token을 모두 삭제한다")
    void changePassword_revokesRefreshTokens() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");

        credentialService.changePassword(1L, passwordChange("old", "newpassword"));

        verify(sessionRevocationService).deleteRefreshTokensAfterCommit(1L);
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 tokenVersion이 1 증가한다")
    void changePassword_increasesTokenVersion() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        int before = user.getTokenVersion();

        credentialService.changePassword(1L, passwordChange("old", "newpassword"));

        assertThat(user.getTokenVersion()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 tokenVersion이 증가하지 않는다")
    void changePassword_wrongCurrent_noVersionIncrease() {
        loginAsUser();
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        int before = user.getTokenVersion();

        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("bad", "newpassword")))
                .isInstanceOf(UserException.class);

        assertThat(user.getTokenVersion()).isEqualTo(before);
    }

    @Test
    @DisplayName("타인이 비밀번호를 변경하려 하면 tokenVersion이 증가하지 않는다")
    void changePassword_forbidden_noVersionIncrease() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L, passwordChange("old", "newpassword")));

        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 Refresh Token을 삭제하지 않는다")
    void changePassword_wrongCurrent_noRevoke() {
        loginAsUser();
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);

        assertUserError(UserCode.USER_PW_INCORRECT, () -> credentialService.changePassword(1L, passwordChange("bad", "newpassword")));
        assertThat(user.getPassword()).isEqualTo("enc");
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인(ADMIN 포함)이 비밀번호를 변경하려 하면 Refresh Token을 삭제하지 않는다")
    void changePassword_forbidden_noRevoke() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L, passwordChange("old", "newpassword")));
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("비밀번호 변경은 비교 전에 시도를 먼저 세고, 성공하면 같은 키로 초기화한다")
    void changePassword_countsBeforeCompare_resetsOnSuccess() {
        // given
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");

        // when
        credentialService.changePassword(1L, passwordChange("old", "newpassword"));

        // then
        InOrder order = inOrder(attemptLimitRepository, passwordEncoder);
        order.verify(attemptLimitRepository).attempt(ATTEMPT_KEY);
        order.verify(passwordEncoder).matches("old", "enc");
        order.verify(attemptLimitRepository).reset(ATTEMPT_KEY);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 초기화하지 않아 시도 횟수가 유지된다")
    void changePassword_wrongCurrent_noReset() {
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);

        assertUserError(UserCode.USER_PW_INCORRECT, () -> credentialService.changePassword(1L, passwordChange("bad", "newpassword")));

        verify(attemptLimitRepository, never()).reset(any());
    }

    @Test
    @DisplayName("한도를 처음 넘는 시도(LOCKED_NOW)는 비교 없이 429(u013)이고 모든 세션을 무효화한다. 비밀번호·tokenVersion은 그대로다")
    void changePassword_lockedNow_revokesSessions() {
        // given
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.LOCKED_NOW);

        // when, then
        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("old", "newpassword")))
                .isInstanceOfSatisfying(UserException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED);
                    assertThat(e.getCodeData().getCode()).isEqualTo("u013");
                    assertThat(e.getCodeData().getHttpStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                });
        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
        verifyNoInteractions(passwordEncoder);
        verify(attemptLimitRepository, never()).reset(any());
        assertThat(user.getPassword()).isEqualTo("enc");
        assertThat(user.getTokenVersion()).isZero();
        // 일괄 삭제는 SessionRevocationService.revokeAllSessions가 자기 트랜잭션 커밋 후에 하므로 이 서비스는 따로 등록하지 않는다
        verify(sessionRevocationService, never()).deleteRefreshTokensAfterCommit(any());
    }

    @Test
    @DisplayName("이미 잠긴 뒤의 시도(LOCKED)는 429(u013)이고 세션 무효화를 반복하지 않는다")
    void changePassword_locked_noRevoke() {
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.LOCKED);

        assertUserError(UserCode.USER_PW_CHANGE_LOCKED, () -> credentialService.changePassword(1L, passwordChange("old", "newpassword")));

        verifyNoInteractions(sessionRevocationService, passwordEncoder);
        verify(attemptLimitRepository, never()).reset(any());
        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("한도 안(ALLOWED)의 틀린 비밀번호는 세션을 무효화하지 않는다")
    void changePassword_allowed_noSessionRevoke() {
        loginAsUser();
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);

        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("bad", "newpassword")))
                .isInstanceOf(UserException.class);

        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인이 변경하려 하면 시도 횟수를 세지 않는다")
    void changePassword_forbidden_noAttemptCount() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L, passwordChange("old", "newpassword")));

        verifyNoInteractions(attemptLimitRepository);
    }

    // ===== 계정(이메일) 변경 =====

    @Test
    @DisplayName("본인은 현재 비밀번호를 확인한 뒤 이메일을 바꾸고, 시도 기록을 초기화하며 세션은 끊지 않는다")
    void changeAccount_self() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);

        credentialService.changeAccount(1L, account("old"), IP);

        assertThat(user.getEmail()).isEqualTo("new@a.com");
        assertThat(user.getNickname()).isEqualTo("nick");
        assertThat(user.getTokenVersion()).isZero();
        verify(attemptLimitRepository).reset(ATTEMPT_KEY);
        verifyNoInteractions(sessionRevocationService);
        verify(emailVerificationService).onEmailChanged(user);   // 새 이메일은 다시 인증
    }

    @Test
    @DisplayName("이메일의 대소문자만 바꾸면 저장하되 다시 인증하지 않는다")
    void changeAccount_sameEmail_noReverification() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);

        credentialService.changeAccount(1L, AccountChange.builder().currentPassword("old")
                .email(user.getEmail().toUpperCase()).build(), IP);

        assertThat(user.getEmail()).isEqualTo("A@A.COM");
        verify(emailVerificationService, never()).onEmailChanged(any());
    }

    @Test
    @DisplayName("하루 메일 한도를 넘으면 429(a026)이고 이메일은 바뀌지 않는다")
    void changeAccount_mailLimitExceeded() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        willThrow(AuthException.emailVerificationRateLimited())
                .given(emailVerificationService).checkEmailChangeAllowed(IP);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old"), IP))
                .isInstanceOfSatisfying(AuthException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.EMAIL_VERIFICATION_RATE_LIMITED));
        assertThat(user.getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 u009이고 이메일은 바뀌지 않는다")
    void changeAccount_wrongPassword() {
        loginAsUser();
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);

        assertUserError(UserCode.USER_PW_INCORRECT, () -> credentialService.changeAccount(1L, account("bad"), IP));
        assertThat(user.getEmail()).isEqualTo("a@a.com");
        verify(attemptLimitRepository, never()).reset(any());
    }

    @Test
    @DisplayName("관리자가 타인의 계정을 바꿀 때는 관리자 자신의 비밀번호를 확인하고 관리자 키로 시도를 센다")
    void changeAccount_adminOther_checksActorPassword() {
        User admin = admin99();
        given(userRepository.findByIdAndDeletedFalse(99L)).willReturn(Optional.of(admin));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("adminpw", "adminEnc")).willReturn(true);
        TestAuth.login(99L, Role.ADMIN);

        credentialService.changeAccount(1L, account("adminpw"), IP);

        assertThat(user.getEmail()).isEqualTo("new@a.com");
        assertThat(admin.getEmail()).isEqualTo("ad@a.com");
        verify(attemptLimitRepository).attempt(AttemptLimitRepository.passwordChangeKey(99L));
    }

    @Test
    @DisplayName("다른 회원이 쓰는 이메일이면 u008이고 자기 id는 제외하고 검사한다")
    void changeAccount_duplicate() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(userRepository.existsByEmailAndIdNot("new@a.com", 1L)).willReturn(true);

        assertUserError(UserCode.USER_EMAIL_DUPLICATE, () -> credentialService.changeAccount(1L, account("old"), IP));
        assertThat(user.getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("한도를 처음 넘으면 비교 없이 429(u013)이고 모든 세션을 무효화한다")
    void changeAccount_lockedNow_revokes() {
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.LOCKED_NOW);

        assertUserError(UserCode.USER_PW_CHANGE_LOCKED, () -> credentialService.changeAccount(1L, account("old"), IP));
        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
        verifyNoInteractions(passwordEncoder);
        assertThat(user.getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("타인(비관리자)이 바꾸려 하면 accessDenied이고 시도 횟수를 세지 않는다")
    void changeAccount_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> credentialService.changeAccount(1L, account("old"), IP));

        verifyNoInteractions(attemptLimitRepository, userRepository);
    }

    // ---- Redis 장애: 현재 비밀번호 확인 시도 제한은 fail-closed ----

    @Test
    @DisplayName("Redis 장애로 시도 횟수를 못 세면 비밀번호 변경은 실패하고 비밀번호·tokenVersion·세션이 그대로다")
    void changePassword_redisDown_failsClosed() {
        loginAsUser();
        given(attemptLimitRepository.attempt(anyString())).willThrow(new RedisConnectionFailureException("down"));
        int before = user.getTokenVersion();

        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("old", "newpassword")))
                .isInstanceOf(RedisConnectionFailureException.class);

        assertThat(user.getPassword()).isEqualTo("enc");
        assertThat(user.getTokenVersion()).isEqualTo(before);
        verifyNoInteractions(passwordEncoder, sessionRevocationService);
    }

    @Test
    @DisplayName("Redis 장애로 시도 횟수를 못 세면 계정 변경은 실패하고 이메일이 그대로다")
    void changeAccount_redisDown_failsClosed() {
        loginAsUser();
        given(attemptLimitRepository.attempt(anyString())).willThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old"), IP))
                .isInstanceOf(RedisConnectionFailureException.class);

        assertThat(user.getEmail()).isEqualTo("a@a.com");
        verifyNoInteractions(passwordEncoder, emailVerificationService);
    }

    // ===== 탈퇴 =====

    @Test
    @DisplayName("본인 탈퇴: 비교 전에 시도를 세고, 비밀번호가 맞으면 시도 기록을 초기화한 뒤 deleteUser를 부른다")
    void withdraw_self() {
        // given
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);

        // when
        credentialService.withdraw(1L, withdrawRequest("old"));

        // then
        InOrder order = inOrder(attemptLimitRepository, passwordEncoder, userService);
        order.verify(attemptLimitRepository).attempt(ATTEMPT_KEY);
        order.verify(passwordEncoder).matches("old", "enc");
        order.verify(attemptLimitRepository).reset(ATTEMPT_KEY);
        order.verify(userService).deleteUser(1L);
    }

    @Test
    @DisplayName("탈퇴: 현재 비밀번호가 틀리면 u009이고 deleteUser를 부르지 않으며 시도는 세고 초기화하지 않는다")
    void withdraw_wrongPassword() {
        loginAsUser();
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);

        assertUserError(UserCode.USER_PW_INCORRECT, () -> credentialService.withdraw(1L, withdrawRequest("bad")));

        verify(attemptLimitRepository).attempt(ATTEMPT_KEY);
        verify(attemptLimitRepository, never()).reset(any());
        verifyNoInteractions(userService, sessionRevocationService);
    }

    @Test
    @DisplayName("탈퇴: 한도를 처음 넘으면(LOCKED_NOW) 비교 없이 429(u013)이고 모든 세션을 무효화하며 deleteUser를 부르지 않는다")
    void withdraw_lockedNow() {
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.LOCKED_NOW);

        assertThatThrownBy(() -> credentialService.withdraw(1L, withdrawRequest("old")))
                .isInstanceOfSatisfying(UserException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED);
                    assertThat(e.getCodeData().getCode()).isEqualTo("u013");
                });

        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
        verifyNoInteractions(passwordEncoder, userService);
        verify(attemptLimitRepository, never()).reset(any());
    }

    @Test
    @DisplayName("탈퇴: 이미 잠긴 뒤(LOCKED)에는 429(u013)이고 세션 무효화를 반복하지 않는다")
    void withdraw_locked() {
        loginAsUser();
        given(attemptLimitRepository.attempt(ATTEMPT_KEY)).willReturn(AttemptResult.LOCKED);

        assertUserError(UserCode.USER_PW_CHANGE_LOCKED, () -> credentialService.withdraw(1L, withdrawRequest("old")));

        verifyNoInteractions(sessionRevocationService, passwordEncoder, userService);
    }

    @Test
    @DisplayName("탈퇴는 비밀번호 변경·계정 변경과 같은 시도 키를 쓴다(합산)")
    void withdraw_sharesAttemptKeyWithChangePassword() {
        loginAsUser();
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(false);

        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("bad", "newpassword"))).isInstanceOf(UserException.class);
        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("bad"), IP)).isInstanceOf(UserException.class);
        assertThatThrownBy(() -> credentialService.withdraw(1L, withdrawRequest("bad"))).isInstanceOf(UserException.class);

        verify(attemptLimitRepository, times(3)).attempt(ATTEMPT_KEY);
        verify(attemptLimitRepository, never()).attempt(argThat(k -> !k.equals(ATTEMPT_KEY)));
    }

    @Test
    @DisplayName("관리자가 타인을 탈퇴시킬 때는 관리자 자신의 비밀번호를 확인하고, 시도 키도 관리자 id다")
    void withdraw_adminOther_checksActorPassword() {
        given(userRepository.findByIdAndDeletedFalse(99L)).willReturn(Optional.of(admin99()));
        given(passwordEncoder.matches("adminpw", "adminEnc")).willReturn(true);
        TestAuth.login(99L, Role.ADMIN);

        credentialService.withdraw(1L, withdrawRequest("adminpw"));

        verify(attemptLimitRepository).attempt(AttemptLimitRepository.passwordChangeKey(99L));
        verify(attemptLimitRepository).reset(AttemptLimitRepository.passwordChangeKey(99L));
        verify(userService).deleteUser(1L);
        verify(passwordEncoder, never()).matches(any(), eq("enc"));
    }

    @Test
    @DisplayName("관리자가 타인을 탈퇴시킬 때 대상의 비밀번호를 보내면 u009이고 탈퇴하지 않는다")
    void withdraw_adminOther_targetPasswordRejected() {
        given(userRepository.findByIdAndDeletedFalse(99L)).willReturn(Optional.of(admin99()));
        given(passwordEncoder.matches("old", "adminEnc")).willReturn(false);
        TestAuth.login(99L, Role.ADMIN);

        assertUserError(UserCode.USER_PW_INCORRECT, () -> credentialService.withdraw(1L, withdrawRequest("old")));

        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("비관리자가 타인을 탈퇴시키려 하면 403(a013)이고 시도를 세지 않으며 회원도 조회하지 않는다")
    void withdraw_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> credentialService.withdraw(1L, withdrawRequest("old")));

        verifyNoInteractions(attemptLimitRepository, userRepository, passwordEncoder, userService);
    }

    @Test
    @DisplayName("탈퇴: 비밀번호 확인 뒤 deleteUser의 예외(마지막 관리자 u016)는 그대로 전파된다")
    void withdraw_lastAdmin_propagates() {
        loginAsUser();
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        willThrow(UserException.lastAdmin()).given(userService).deleteUser(1L);

        assertThatThrownBy(() -> credentialService.withdraw(1L, withdrawRequest("old")))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData().getCode()).isEqualTo("u016"));
    }

    @Test
    @DisplayName("탈퇴: 호출자가 이미 탈퇴·삭제된 회원이면 404(u003)이고 시도를 세지 않는다")
    void withdraw_actorGone() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.withdraw(1L, withdrawRequest("old")))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData().getCode()).isEqualTo("u003"));

        verifyNoInteractions(attemptLimitRepository, userService);
    }

    @Test
    @DisplayName("Redis 장애로 시도 횟수를 못 세면 탈퇴는 실패하고 deleteUser를 부르지 않는다(fail-closed)")
    void withdraw_redisDown_failsClosed() {
        loginAsUser();
        given(attemptLimitRepository.attempt(anyString())).willThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> credentialService.withdraw(1L, withdrawRequest("old")))
                .isInstanceOf(RedisConnectionFailureException.class);

        verifyNoInteractions(passwordEncoder, userService);
    }

    // ---- 확인은 트랜잭션 밖, 변경은 트랜잭션 안: 그 사이 다른 변경이 끼어든 경우 ----

    @Test
    @DisplayName("비밀번호 확인 뒤 트랜잭션 안에서 다시 읽은 회원의 버전이 다르면 409(1003)이고 비밀번호·tokenVersion은 그대로다")
    void changePassword_versionChangedAfterCheck_conflict() {
        User changed = userChangedAfterCheck();
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user), Optional.of(changed));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changePassword(1L, passwordChange("old", "new")))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(ResponseCode.DATA_CONFLICT));
        assertThat(changed.getPassword()).isEqualTo("enc");
        assertThat(changed.getTokenVersion()).isZero();
        verify(sessionRevocationService, never()).deleteRefreshTokensAfterCommit(any());
    }

    @Test
    @DisplayName("비밀번호 확인 뒤 트랜잭션 안에서 다시 읽을 때 탈퇴했으면 404이고 세션 삭제를 등록하지 않는다")
    void changePassword_withdrawnAfterCheck_notFound() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user), Optional.empty());
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        assertUserError(UserCode.USER_NOT_FOUND, () -> credentialService.changePassword(1L, passwordChange("old", "new")));
        verify(sessionRevocationService, never()).deleteRefreshTokensAfterCommit(any());
    }

    @Test
    @DisplayName("계정 변경도 확인 뒤 호출자의 버전이 바뀌었으면 409(1003)이고 이메일은 그대로다")
    void changeAccount_versionChangedAfterCheck_conflict() {
        User changed = userChangedAfterCheck();
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user), Optional.of(changed));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old"), IP))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(ResponseCode.DATA_CONFLICT));
        assertThat(changed.getEmail()).isEqualTo("a@a.com");
        verify(emailVerificationService, never()).onEmailChanged(any());
    }
}
