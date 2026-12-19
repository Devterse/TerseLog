package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository.AttemptResult;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import com.devterse.terselog.support.TestAuth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

// 비밀번호·계정 변경(CredentialService). UserServiceImpl에서 auth로 옮기면서 테스트도 함께 옮겼다
@ExtendWith(MockitoExtension.class)
class CredentialServiceTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AttemptLimitRepository loginAttemptRepository;
    @Mock SessionRevocationService sessionRevocationService;
    @Mock EmailVerificationService emailVerificationService;
    @InjectMocks CredentialService credentialService;

    User user;

    @BeforeEach
    void setUp() {
        user = User.builder().username("a").email("a@a.com").nickname("nick").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        // 시도 한도 안(기본)으로 둔다. 잠금 시나리오는 각 테스트에서 다시 stub한다
        org.mockito.Mockito.lenient().when(loginAttemptRepository.attempt(anyString())).thenReturn(AttemptResult.ALLOWED);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void assertDenied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AuthException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(SecurityCode.ACCESS_DENIED));
    }

    @Test
    @DisplayName("ADMIN이라도 타인의 비밀번호는 변경할 수 없다")
    void changePassword_adminOther() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("new").build()));
        assertThat(user.getPassword()).isEqualTo("enc");
    }

    @Test
    @DisplayName("본인은 비밀번호를 변경할 수 있다")
    void changePassword_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        credentialService.changePassword(1L, PasswordChange.builder().currentPassword("old").newPassword("new").build());

        assertThat(user.getPassword()).isEqualTo("enc2");
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 해당 회원의 Refresh Token을 모두 삭제한다")
    void changePassword_revokesRefreshTokens() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        credentialService.changePassword(1L, PasswordChange.builder().currentPassword("old").newPassword("newpassword").build());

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

        credentialService.changePassword(1L, PasswordChange.builder().currentPassword("old").newPassword("newpassword").build());

        assertThat(user.getTokenVersion()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 tokenVersion이 증가하지 않는다")
    void changePassword_wrongCurrent_noVersionIncrease() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);
        int before = user.getTokenVersion();

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOf(UserException.class);

        assertThat(user.getTokenVersion()).isEqualTo(before);
    }

    @Test
    @DisplayName("타인이 비밀번호를 변경하려 하면 tokenVersion이 증가하지 않는다")
    void changePassword_forbidden_noVersionIncrease() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()));

        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 Refresh Token을 삭제하지 않는다")
    void changePassword_wrongCurrent_noRevoke() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));
        assertThat(user.getPassword()).isEqualTo("enc");
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인(ADMIN 포함)이 비밀번호를 변경하려 하면 Refresh Token을 삭제하지 않는다")
    void changePassword_forbidden_noRevoke() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()));
        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("비밀번호 변경은 비교 전에 시도를 먼저 세고, 성공하면 같은 키로 초기화한다")
    void changePassword_countsBeforeCompare_resetsOnSuccess() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(AttemptLimitRepository.passwordChangeKey(1L))).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        // when
        credentialService.changePassword(1L, PasswordChange.builder().currentPassword("old").newPassword("newpassword").build());

        // then
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(loginAttemptRepository, passwordEncoder);
        order.verify(loginAttemptRepository).attempt(AttemptLimitRepository.passwordChangeKey(1L));
        order.verify(passwordEncoder).matches("old", "enc");
        order.verify(loginAttemptRepository).reset(AttemptLimitRepository.passwordChangeKey(1L));
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 초기화하지 않아 시도 횟수가 유지된다")
    void changePassword_wrongCurrent_noReset() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(AttemptLimitRepository.passwordChangeKey(1L))).willReturn(AttemptResult.ALLOWED);
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));

        verify(loginAttemptRepository, never()).reset(any());
    }

    @Test
    @DisplayName("한도를 처음 넘는 시도(LOCKED_NOW)는 비교 없이 429(u013)이고 모든 세션을 무효화한다. 비밀번호·tokenVersion은 그대로다")
    void changePassword_lockedNow_revokesSessions() {
        // given
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(AttemptLimitRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED_NOW);
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class, e -> {
                    assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED);
                    assertThat(e.getCodeData().getCode()).isEqualTo("u013");
                    assertThat(e.getCodeData().getHttpStatus()).isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
                });
        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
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
        given(loginAttemptRepository.attempt(AttemptLimitRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED));

        verifyNoInteractions(sessionRevocationService, passwordEncoder);
        verify(loginAttemptRepository, never()).reset(any());
        assertThat(user.getTokenVersion()).isZero();
    }

    @Test
    @DisplayName("한도 안(ALLOWED)의 틀린 비밀번호는 세션을 무효화하지 않는다")
    void changePassword_allowed_noSessionRevoke() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOf(UserException.class);

        verifyNoInteractions(sessionRevocationService);
    }

    @Test
    @DisplayName("타인이 변경하려 하면 시도 횟수를 세지 않는다")
    void changePassword_forbidden_noAttemptCount() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()));

        verifyNoInteractions(loginAttemptRepository);
    }

    // ===== 계정(아이디·이메일) 변경 =====

    private static AccountChange account(String currentPassword) {
        return AccountChange.builder().currentPassword(currentPassword).username("new").email("new@a.com").build();
    }

    @Test
    @DisplayName("본인은 현재 비밀번호를 확인한 뒤 아이디·이메일을 바꾸고, 시도 기록을 초기화하며 세션은 끊지 않는다")
    void changeAccount_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        TestAuth.login(1L, Role.USER);

        credentialService.changeAccount(1L, account("old"));

        assertThat(user.getUsername()).isEqualTo("new");
        assertThat(user.getEmail()).isEqualTo("new@a.com");
        assertThat(user.getNickname()).isEqualTo("nick");
        assertThat(user.getTokenVersion()).isZero();
        verify(loginAttemptRepository).reset(AttemptLimitRepository.passwordChangeKey(1L));
        verifyNoInteractions(sessionRevocationService);
        verify(emailVerificationService).onEmailChanged(user);   // 새 이메일은 다시 인증
    }

    @Test
    @DisplayName("이메일을 그대로 두고(대소문자만 달라도) 아이디만 바꾸면 다시 인증하지 않는다")
    void changeAccount_sameEmail_noReverification() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        TestAuth.login(1L, Role.USER);

        credentialService.changeAccount(1L, AccountChange.builder().currentPassword("old").username("new")
                .email(user.getEmail().toUpperCase()).build());

        assertThat(user.getUsername()).isEqualTo("new");
        verifyNoInteractions(emailVerificationService);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 u009이고 아이디·이메일은 바뀌지 않는다")
    void changeAccount_wrongPassword() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("bad")))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));
        assertThat(user.getUsername()).isEqualTo("a");
        assertThat(user.getEmail()).isEqualTo("a@a.com");
        verify(loginAttemptRepository, never()).reset(any());
    }

    @Test
    @DisplayName("관리자가 타인의 계정을 바꿀 때는 관리자 자신의 비밀번호를 확인하고 관리자 키로 시도를 센다")
    void changeAccount_adminOther_checksActorPassword() {
        User admin = User.builder().username("admin").email("ad@a.com").nickname("admin").password("adminEnc").roles(Set.of(Role.ADMIN)).build();
        ReflectionTestUtils.setField(admin, "id", 99L);
        given(userRepository.findByIdAndDeletedFalse(99L)).willReturn(Optional.of(admin));
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("adminpw", "adminEnc")).willReturn(true);
        TestAuth.login(99L, Role.ADMIN);

        credentialService.changeAccount(1L, account("adminpw"));

        assertThat(user.getUsername()).isEqualTo("new");
        assertThat(admin.getUsername()).isEqualTo("admin");
        verify(loginAttemptRepository).attempt(AttemptLimitRepository.passwordChangeKey(99L));
    }

    @Test
    @DisplayName("다른 회원이 쓰는 아이디·이메일이면 u008이고 자기 id는 제외하고 검사한다")
    void changeAccount_duplicate() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(userRepository.existsByUsernameAndIdNot("new", 1L)).willReturn(false);
        given(userRepository.existsByEmailAndIdNot("new@a.com", 1L)).willReturn(true);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old")))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NAME_DUPLICATE));
        assertThat(user.getUsername()).isEqualTo("a");
    }

    @Test
    @DisplayName("한도를 처음 넘으면 비교 없이 429(u013)이고 모든 세션을 무효화한다")
    void changeAccount_lockedNow_revokes() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(AttemptLimitRepository.passwordChangeKey(1L))).willReturn(AttemptResult.LOCKED_NOW);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old")))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_CHANGE_LOCKED));
        verify(sessionRevocationService).revokeAllSessionsOrDeleteRefresh(1L);
        verifyNoInteractions(passwordEncoder);
        assertThat(user.getUsername()).isEqualTo("a");
    }

    @Test
    @DisplayName("타인(비관리자)이 바꾸려 하면 accessDenied이고 시도 횟수를 세지 않는다")
    void changeAccount_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> credentialService.changeAccount(1L, account("old")));

        verifyNoInteractions(loginAttemptRepository, userRepository);
    }

    // ---- Redis 장애: 현재 비밀번호 확인 시도 제한은 fail-closed ----

    @Test
    @DisplayName("Redis 장애로 시도 횟수를 못 세면 비밀번호 변경은 실패하고 비밀번호·tokenVersion·세션이 그대로다")
    void changePassword_redisDown_failsClosed() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(anyString())).willThrow(new RedisConnectionFailureException("down"));
        TestAuth.login(1L, Role.USER);
        int before = user.getTokenVersion();

        assertThatThrownBy(() -> credentialService.changePassword(1L,
                PasswordChange.builder().currentPassword("old").newPassword("newpassword").build()))
                .isInstanceOf(RedisConnectionFailureException.class);

        assertThat(user.getPassword()).isEqualTo("enc");
        assertThat(user.getTokenVersion()).isEqualTo(before);
        verifyNoInteractions(passwordEncoder, sessionRevocationService);
    }

    @Test
    @DisplayName("Redis 장애로 시도 횟수를 못 세면 계정 변경은 실패하고 아이디·이메일이 그대로다")
    void changeAccount_redisDown_failsClosed() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        given(loginAttemptRepository.attempt(anyString())).willThrow(new RedisConnectionFailureException("down"));
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> credentialService.changeAccount(1L, account("old")))
                .isInstanceOf(RedisConnectionFailureException.class);

        assertThat(user.getUsername()).isEqualTo("a");
        assertThat(user.getEmail()).isEqualTo("a@a.com");
        verifyNoInteractions(passwordEncoder, emailVerificationService);
    }
}
