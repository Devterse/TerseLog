package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.context.ApplicationEventPublisher;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock UserJoinRateLimiter joinRateLimiter;
    @Spy TransactionOperations transaction = TransactionOperations.withoutTransaction();
    @InjectMocks UserService userService;

    User user;

    @BeforeEach
    void setUp() {
        user = User.builder().email("a@a.com").nickname("nick").password("enc").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.clearSynchronization();
    }

    // 탈퇴·역할 변경은 활성 관리자 id(락 없음) 조회 후 관련 회원을 한 문장으로 잠가 읽는다. 잠금 조회 결과를 스텁한다
    private void stubLock(User... locked) {
        given(userRepository.findAllByIdForUpdate(anyCollection())).willReturn(java.util.List.of(locked));
    }

    private UserEdit edit() {
        return UserEdit.builder().nickname("newnick").build();
    }

    private void assertDenied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(SecurityCode.ACCESS_DENIED));
    }

    @Test
    @DisplayName("본인이 탈퇴하면 행은 남기고 익명화하고, Refresh Token 삭제를 맡길 탈퇴 이벤트를 발행한다")
    void deleteUser_self() {
        // given
        stubLock(user);
        TestAuth.login(1L, Role.USER);

        // when
        userService.deleteUser(1L);

        // then
        assertThat(user.isDeleted()).isTrue();
        assertThat(user.getEmail()).isEqualTo("deleted-1");
        assertThat(user.getEmail()).isEqualTo("deleted-1");
        assertThat(user.getNickname()).isEqualTo("deleted-1");
        assertThat(user.getPassword()).isEmpty();
        assertThat(user.getTokenVersion()).isEqualTo(1);
        verify(userRepository, never()).delete(any());
        // 커밋 후 Refresh Token 삭제(SessionRevocationService)는 이벤트를 받은 도메인이 한다
        verify(eventPublisher).publishEvent(new UserWithdrawnEvent(1L));
    }

    @Test
    @DisplayName("ADMIN은 타인을 탈퇴 처리할 수 있다")
    void deleteUser_admin() {
        // given
        stubLock(user, adminActor(99L));
        TestAuth.login(99L, Role.ADMIN);

        // when
        userService.deleteUser(1L);

        // then
        assertThat(user.isDeleted()).isTrue();
        verify(eventPublisher).publishEvent(new UserWithdrawnEvent(1L));
    }

    private User adminActor(long id) {
        User actor = User.builder().email("a" + id + "@a.com").nickname("adm" + id).password("enc")
                .roles(Set.of(Role.ADMIN)).build();
        ReflectionTestUtils.setField(actor, "id", id);
        return actor;
    }

    @Test
    @DisplayName("토큰상 ADMIN인 호출자가 락 뒤 USER로 회수돼 있으면 타인 탈퇴는 403(a013)이고 변경·이벤트가 없다")
    void deleteUser_actorRevokedAfterLock() {
        User actor = adminActor(99L);
        actor.changeRole(Role.USER);
        stubLock(user, actor);
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.deleteUser(1L));
        assertThat(user.isDeleted()).isFalse();
        assertThat(user.getTokenVersion()).isZero();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("토큰상 ADMIN인 호출자가 락 뒤 탈퇴 상태이면 타인 탈퇴는 403(a013)이다")
    void deleteUser_actorWithdrawnAfterLock() {
        User actor = adminActor(99L);
        actor.withdraw();
        stubLock(user, actor);
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.deleteUser(1L));
        assertThat(user.isDeleted()).isFalse();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("토큰상 ADMIN인 호출자가 잠금 결과에 없으면(행 없음) 타인 탈퇴는 403(a013)이다")
    void deleteUser_actorMissingFromLock() {
        stubLock(user);
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.deleteUser(1L));
        assertThat(user.isDeleted()).isFalse();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("호출자가 락 뒤 비관리자이고 대상도 없으면 404가 아니라 403(a013)이다(확인 순서)")
    void deleteUser_actorRevoked_targetMissing_forbiddenFirst() {
        User actor = adminActor(99L);
        actor.changeRole(Role.USER);
        stubLock(actor);
        TestAuth.login(99L, Role.ADMIN);

        assertDenied(() -> userService.deleteUser(1L));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("본인 탈퇴는 락 뒤 호출자 재확인을 하지 않는다(DB상 USER여도 진행)")
    void deleteUser_self_noActorRecheck() {
        stubLock(user);   // user는 USER 역할
        TestAuth.login(1L, Role.ADMIN);   // 토큰만 ADMIN이어도 본인 탈퇴는 본인 경로

        userService.deleteUser(1L);

        assertThat(user.isDeleted()).isTrue();
        verify(eventPublisher).publishEvent(new UserWithdrawnEvent(1L));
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
        stubLock();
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
        stubLock(user);
        TestAuth.login(1L, Role.USER);

        // when, then
        org.assertj.core.api.Assertions.assertThatCode(() -> userService.deleteUser(1L)).doesNotThrowAnyException();
        assertThat(user.isDeleted()).isTrue();
    }

    private void verifyNoExistsChecks() {
        verifyNoInteractions(eventPublisher);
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
    @DisplayName("가입은 IP 한도를 먼저 확인하고, 미인증 회원을 저장한 뒤 가입 이벤트를 발행한다")
    void join_savesUnverifiedAndPublishesEvent() {
        // given
        given(passwordEncoder.encode("password1")).willReturn("enc");
        com.devterse.terselog.api.user.dto.request.UserJoin join = com.devterse.terselog.api.user.dto.request.UserJoin.builder()
                .email("n@a.com").nickname("nick").password("password1").build();
        org.mockito.ArgumentCaptor<User> saved = org.mockito.ArgumentCaptor.forClass(User.class);

        // when
        userService.join(join, "203.0.113.1");

        // then
        var order = org.mockito.Mockito.inOrder(joinRateLimiter, userRepository, eventPublisher);
        order.verify(joinRateLimiter).check("203.0.113.1");
        order.verify(userRepository).save(saved.capture());
        order.verify(eventPublisher).publishEvent(new com.devterse.terselog.api.user.event.UserJoinedEvent(null, "n@a.com"));
        assertThat(saved.getValue().isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("가입 한도를 넘으면 중복 확인·저장 없이 u017이다")
    void join_rateLimited() {
        // given
        org.mockito.BDDMockito.willThrow(UserException.joinRateLimited()).given(joinRateLimiter).check("203.0.113.1");
        com.devterse.terselog.api.user.dto.request.UserJoin join = com.devterse.terselog.api.user.dto.request.UserJoin.builder()
                .email("n@a.com").nickname("nick").password("password1").build();

        // when, then
        assertThatThrownBy(() -> userService.join(join, "203.0.113.1")).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_JOIN_RATE_LIMITED));
        org.mockito.Mockito.verifyNoInteractions(userRepository, eventPublisher, passwordEncoder);
        verify(transaction, never()).execute(any());   // 429면 bcrypt·DB 트랜잭션(연결)을 시작하지 않는다
    }

    @Test
    @DisplayName("이미 쓰는 닉네임으로 가입하면 USER_NICKNAME_DUPLICATE이고 저장하지 않는다")
    void join_nicknameDuplicate() {
        // given
        given(userRepository.existsByNickname("nick")).willReturn(true);
        com.devterse.terselog.api.user.dto.request.UserJoin join = com.devterse.terselog.api.user.dto.request.UserJoin.builder()
                .email("n@a.com").nickname("nick").password("password1").build();

        // when, then
        assertThatThrownBy(() -> userService.join(join, "203.0.113.1")).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NICKNAME_DUPLICATE));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("운영자로 오해할 닉네임으로 가입하면 USER_NICKNAME_RESERVED이고 저장하지 않는다")
    void join_nicknameReserved() {
        com.devterse.terselog.api.user.dto.request.UserJoin join = com.devterse.terselog.api.user.dto.request.UserJoin.builder()
                .email("n@a.com").nickname("관리자").password("password1").build();

        assertThatThrownBy(() -> userService.join(join, "203.0.113.1")).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NICKNAME_RESERVED));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("일반 회원의 닉네임은 관리자가 수정해도 운영자로 오해할 이름으로 바꿀 수 없다")
    void editUser_nicknameReserved() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        assertThatThrownBy(() -> userService.editUser(1L, UserEdit.builder().nickname("관리자").build()))
                .isInstanceOfSatisfying(UserException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_NICKNAME_RESERVED));
        assertThat(user.getNickname()).isEqualTo("nick");
    }

    @Test
    @DisplayName("관리자 회원은 '관리자'를 닉네임으로 쓸 수 있다")
    void editUser_adminUsesReservedNickname() {
        User admin = adminActor(99L);
        given(userRepository.findByIdAndDeletedFalse(99L)).willReturn(Optional.of(admin));
        TestAuth.login(99L, Role.ADMIN);

        userService.editUser(99L, UserEdit.builder().nickname("관리자").build());

        assertThat(admin.getNickname()).isEqualTo("관리자");
    }

    @Test
    @DisplayName("본인은 닉네임을 수정할 수 있고 이메일은 바뀌지 않는다")
    void editUser_self() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(1L, Role.USER);

        userService.editUser(1L, edit());

        assertThat(user.getNickname()).isEqualTo("newnick");
        assertThat(user.getEmail()).isEqualTo("a@a.com");
        assertThat(user.getEmail()).isEqualTo("a@a.com");
    }

    @Test
    @DisplayName("ADMIN은 타인 닉네임을 수정할 수 있다")
    void editUser_admin() {
        given(userRepository.findByIdAndDeletedFalse(1L)).willReturn(Optional.of(user));
        TestAuth.login(99L, Role.ADMIN);

        userService.editUser(1L, edit());

        assertThat(user.getNickname()).isEqualTo("newnick");
    }

    @Test
    @DisplayName("타인이 수정하면 accessDenied")
    void editUser_forbidden() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.editUser(1L, edit()));
        assertThat(user.getNickname()).isEqualTo("nick");
    }

    @Test
    @DisplayName("회원 삭제가 권한 때문에 거부되면 탈퇴 이벤트를 발행하지 않는다(Refresh Token 삭제 없음)")
    void deleteUser_forbidden_noRevoke() {
        TestAuth.login(2L, Role.USER);

        assertDenied(() -> userService.deleteUser(1L));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("회원이 없거나 이미 탈퇴해 실패하면 탈퇴 이벤트를 발행하지 않는다")
    void deleteUser_failure_noRevoke() {
        // given
        stubLock();
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> userService.deleteUser(1L)).isInstanceOf(UserException.class);
        verifyNoInteractions(eventPublisher);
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
}
