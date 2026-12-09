package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.constants.AuthCode;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.security.TestAuth;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.chat.repository.ChatMessageRepository;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock UserRepository userRepository;
    @Mock PostRepository postRepository;
    @Mock CommentRepository commentRepository;
    @Mock ChatMemberRepository chatMemberRepository;
    @Mock ChatMessageRepository chatMessageRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @InjectMocks UserServiceImpl userService;

    User user;

    @BeforeEach
    void setUp() {
        user = User.builder().username("a").email("a@a.com").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private void rollback() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
    }

    private UserEdit edit() {
        return UserEdit.builder().username("new").email("new@a.com").build();
    }

    private void assertDenied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AuthException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(AuthCode.ACCESS_DENIED));
    }

    @Test
    @DisplayName("본인은 회원을 삭제할 수 있다")
    void deleteUser_self() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.deleteUser(1L);

        verify(userRepository).delete(user);
        verifyNoInteractions(refreshTokenRepository); // 커밋 전에는 삭제하지 않는다
        commit();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("커밋 후 Refresh Token 일괄 삭제가 실패해도 afterCommit은 예외를 전파하지 않는다")
    void deleteUser_afterCommitFailure_notPropagated() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        org.mockito.BDDMockito.willThrow(new RuntimeException("redis down"))
                .given(refreshTokenRepository).deleteAllByUserId(1L);
        TestAuth.login(1L, Role.USER);

        userService.deleteUser(1L);

        org.assertj.core.api.Assertions.assertThatCode(this::commit).doesNotThrowAnyException();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("회원 삭제 트랜잭션이 롤백되면 Refresh Token을 삭제하지 않는다")
    void deleteUser_rollback_noRevoke() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.deleteUser(1L);
        rollback();

        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("비밀번호 변경 트랜잭션이 롤백되면 Refresh Token을 삭제하지 않는다")
    void changePassword_rollback_noRevoke() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("newpassword").build());
        rollback();

        verifyNoInteractions(refreshTokenRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"username", "email"})
    @DisplayName("다른 회원이 쓰는 username/email로 수정하면 duplicate이고 자기 id는 제외하고 검사한다")
    void editUser_duplicate(String field) {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        if (field.equals("username")) given(userRepository.existsByUsernameAndIdNot("new", 1L)).willReturn(true);
        else given(userRepository.existsByEmailAndIdNot("new@a.com", 1L)).willReturn(true);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.editUser(1L, edit())).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NAME_DUPLICATE));
        assertThat(user.getUsername()).isEqualTo("a");
    }

    @Test
    @DisplayName("ADMIN은 타인을 삭제할 수 있다")
    void deleteUser_admin() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        userService.deleteUser(1L);

        verify(userRepository).delete(user);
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
        given(userRepository.findById(1L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.deleteUser(1L))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NOT_FOUND));
        verifyNoExistsChecks();
        verify(userRepository, never()).delete(any());
    }

    @ParameterizedTest(name = "활동 종류 {0}")
    @ValueSource(ints = {0, 1, 2, 3})
    @DisplayName("게시글·댓글·채팅멤버·채팅메시지 중 하나라도 있으면 USER_HAS_ACTIVITY")
    void deleteUser_hasActivity(int kind) {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        // 하나만 true인 경우(단락 평가로 앞쪽이 true면 뒤는 호출되지 않을 수 있어 lenient)
        lenient().when(postRepository.existsByUserId(1L)).thenReturn(kind == 0);
        lenient().when(commentRepository.existsByUserId(1L)).thenReturn(kind == 1);
        lenient().when(chatMemberRepository.existsByUserId(1L)).thenReturn(kind == 2);
        lenient().when(chatMessageRepository.existsBySenderId(1L)).thenReturn(kind == 3);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.deleteUser(1L))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_HAS_ACTIVITY));
        verify(userRepository, never()).delete(any());
    }

    @Test
    @DisplayName("활동이 모두 없으면 4개 검사를 거쳐 삭제된다")
    void deleteUser_noActivity() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.deleteUser(1L);

        verify(postRepository).existsByUserId(1L);
        verify(commentRepository).existsByUserId(1L);
        verify(chatMemberRepository).existsByUserId(1L);
        verify(chatMessageRepository).existsBySenderId(1L);
        verify(userRepository).delete(user);
    }

    private void verifyNoExistsChecks() {
        verifyNoInteractions(postRepository, commentRepository, chatMemberRepository, chatMessageRepository);
    }

    @Test
    @DisplayName("본인은 회원 정보를 수정할 수 있다")
    void editUser_self() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.editUser(1L, edit());

        assertThat(user.getUsername()).isEqualTo("new");
        assertThat(user.getEmail()).isEqualTo("new@a.com");
    }

    @Test
    @DisplayName("ADMIN은 타인 정보를 수정할 수 있다")
    void editUser_admin() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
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
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("new")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("new").build());

        assertThat(user.getPassword()).isEqualTo("enc2");
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 해당 회원의 Refresh Token을 모두 삭제한다")
    void changePassword_revokesRefreshTokens() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("old", "enc")).willReturn(true);
        given(passwordEncoder.encode("newpassword")).willReturn("enc2");
        TestAuth.login(1L, Role.USER);

        userService.changePassword(1L, ChangePassword.builder().currentPassword("old").newPassword("newpassword").build());

        verifyNoInteractions(refreshTokenRepository);
        commit();
        verify(refreshTokenRepository).deleteAllByUserId(1L);
    }

    @Test
    @DisplayName("비밀번호 변경 성공 시 tokenVersion이 1 증가한다")
    void changePassword_increasesTokenVersion() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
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
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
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
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("bad", "enc")).willReturn(false);
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("bad").newPassword("newpassword").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_PW_INCORRECT));
        assertThat(user.getPassword()).isEqualTo("enc");
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("타인(ADMIN 포함)이 비밀번호를 변경하려 하면 Refresh Token을 삭제하지 않는다")
    void changePassword_forbidden_noRevoke() {
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.changePassword(1L,
                ChangePassword.builder().currentPassword("old").newPassword("newpassword").build()));
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("회원 삭제가 권한 때문에 거부되면 Refresh Token을 삭제하지 않는다")
    void deleteUser_forbidden_noRevoke() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.deleteUser(1L));
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("회원이 없거나 활동 기록이 있어 삭제가 실패하면 Refresh Token을 삭제하지 않는다")
    void deleteUser_failure_noRevoke() {
        given(userRepository.findById(1L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);
        assertThatThrownBy(() -> userService.deleteUser(1L)).isInstanceOf(UserException.class);

        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(postRepository.existsByUserId(1L)).willReturn(true);
        assertThatThrownBy(() -> userService.deleteUser(1L)).isInstanceOf(UserException.class);

        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @DisplayName("본인은 회원 정보를 조회할 수 있다")
    void getUserById_self() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        assertThat(userService.getUserById(1L).getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("ADMIN은 타인 정보를 조회할 수 있다")
    void getUserById_admin() {
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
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
}
