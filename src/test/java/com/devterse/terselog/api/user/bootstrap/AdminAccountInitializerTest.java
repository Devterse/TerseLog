package com.devterse.terselog.api.user.bootstrap;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class AdminAccountInitializerTest {

    static final String EMAIL = "boss-secret@example.com";
    static final String NICKNAME = "BossNick";
    static final String PASSWORD = "Sup3r-secret-pw!";

    static ValidatorFactory factory;
    static Validator validator;

    UserRepository userRepository;
    PasswordEncoder passwordEncoder;
    PlatformTransactionManager txManager;

    @BeforeAll
    static void initValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(passwordEncoder.encode(any())).thenReturn("ENCODED");
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            ReflectionTestUtils.setField(u, "id", 77L);
            return u;
        });
    }

    private AdminAccountInitializer initializer(String email, String nickname, String password, boolean fail) {
        return new AdminAccountInitializer(new AdminAccountProperties(email, nickname, password, fail),
                userRepository, passwordEncoder, validator, txManager);
    }

    private AdminAccountInitializer full(boolean fail) {
        return initializer(EMAIL, NICKNAME, PASSWORD, fail);
    }

    private void assertNoSecrets(CapturedOutput output, Throwable e) {
        String all = output.getAll() + (e == null ? "" : e.getMessage());
        assertThat(all).doesNotContain(EMAIL).doesNotContain(NICKNAME).doesNotContain(PASSWORD);
    }

    @Test
    @DisplayName("활성 관리자가 있으면 만들지 않고 값 제거를 권하는 로그만 남긴다")
    void adminExists_skips(CapturedOutput output) {
        when(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).thenReturn(true);

        assertThatCode(() -> full(true).run(null)).doesNotThrowAnyException();

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).contains("무시합니다");
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("활성 관리자가 있고 값도 없으면 아무 로그 없이 건너뛴다")
    void adminExists_noValues_silent(CapturedOutput output) {
        when(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).thenReturn(true);

        initializer(null, null, null, true).run(null);

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).doesNotContain("무시합니다");
    }

    @Test
    @DisplayName("관리자도 값도 없으면 경고만 남기고 fail-on-invalid=true여도 기동한다")
    void noAdmin_noValues_warns(CapturedOutput output) {
        assertThatCode(() -> initializer("", "", "", true).run(null)).doesNotThrowAnyException();

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).contains("활성 관리자가 없습니다");
    }

    @Test
    @DisplayName("첫 관리자는 일반 회원에게 막힌 '관리자' 닉네임을 쓸 수 있다")
    void createsAdmin_withReservedNickname() {
        initializer(EMAIL, "관리자", PASSWORD, true).run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getNickname()).isEqualTo("관리자");
    }

    @Test
    @DisplayName("값이 모두 유효하고 충돌이 없으면 USER가 아닌 {ADMIN} 회원을 만들고 id만 로그에 남긴다")
    void createsAdmin(CapturedOutput output) {
        full(true).run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getRoles()).containsExactly(Role.ADMIN);
        assertThat(saved.getEmail()).isEqualTo(EMAIL);
        assertThat(saved.getNickname()).isEqualTo(NICKNAME);
        assertThat(saved.getPassword()).isEqualTo("ENCODED").isNotEqualTo(PASSWORD);
        assertThat(saved.isDeleted()).isFalse();
        assertThat(output.getAll()).contains("userId=77");
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("일부 값만 있으면 fail-on-invalid=true는 누락된 환경변수 이름만 담아 실패한다")
    void partial_failTrue(CapturedOutput output) {
        AdminAccountInitializer init = initializer(EMAIL, null, PASSWORD, true);

        assertThatThrownBy(() -> init.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_NICKNAME")
                .hasMessageNotContaining("ADMIN_EMAIL")
                .satisfies(e -> assertNoSecrets(output, e));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("일부 값만 있으면 fail-on-invalid=false는 경고 후 만들지 않고 기동한다")
    void partial_failFalse(CapturedOutput output) {
        assertThatCode(() -> initializer(null, NICKNAME, null, false).run(null)).doesNotThrowAnyException();

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).contains("ADMIN_EMAIL").contains("ADMIN_PASSWORD").doesNotContain("ADMIN_NICKNAME");
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("회원가입 규칙을 어기면(닉네임 특수문자·짧은 비밀번호) fail-on-invalid=true는 환경변수 이름만 담아 실패한다")
    void invalid_failTrue(CapturedOutput output) {
        AdminAccountInitializer init = initializer(EMAIL, "BAD!", "short", true);

        assertThatThrownBy(() -> init.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_NICKNAME").hasMessageContaining("ADMIN_PASSWORD")
                .hasMessageNotContaining("ADMIN_EMAIL")
                .hasMessageNotContaining("BAD!").hasMessageNotContaining("short")
                .satisfies(e -> assertNoSecrets(output, e));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("회원가입 규칙을 어기면 fail-on-invalid=false는 경고만 남기고 만들지 않는다. 형식이 잘못된 이메일 값도 로그에 없다")
    void invalid_failFalse(CapturedOutput output) {
        String badEmail = "not-an-email-value";
        assertThatCode(() -> initializer(badEmail, NICKNAME, PASSWORD, false).run(null)).doesNotThrowAnyException();

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).contains("ADMIN_EMAIL").doesNotContain(badEmail);
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("bcrypt 72바이트를 넘는 비밀번호는 규칙 위반이다(UserJoin 검증 재사용)")
    void invalid_passwordBytes() {
        String longKorean = "가".repeat(30);   // 30자(길이 OK) = 90바이트
        AdminAccountInitializer init = initializer(EMAIL, NICKNAME, longKorean, true);

        assertThatThrownBy(() -> init.run(null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    @DisplayName("같은 이메일 회원이 있으면 승격하지 않고(true는 실패, 환경변수 이름만)")
    void emailConflict_failTrue(CapturedOutput output) {
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);

        assertThatThrownBy(() -> full(true).run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_EMAIL").hasMessageNotContaining("ADMIN_NICKNAME")
                .satisfies(e -> assertNoSecrets(output, e));
        verify(userRepository, never()).saveAndFlush(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("이메일·닉네임 충돌도 각각 환경변수 이름으로 알린다(false는 경고 후 기동)")
    void emailNicknameConflict_failFalse(CapturedOutput output) {
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        when(userRepository.existsByNickname(NICKNAME)).thenReturn(true);

        assertThatCode(() -> full(false).run(null)).doesNotThrowAnyException();

        verify(userRepository, never()).saveAndFlush(any());
        assertThat(output.getAll()).contains("ADMIN_EMAIL").contains("ADMIN_NICKNAME").doesNotContain("ADMIN_PASSWORD");
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("저장이 유니크 제약으로 실패했는데 다른 인스턴스가 관리자를 만들었으면 조용히 넘어간다")
    void raceLost_adminAppeared(CapturedOutput output) {
        // 처음 확인(run)과 트랜잭션 안 확인은 false, 예외 후 재확인은 true
        when(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).thenReturn(false, false, true);
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup " + PASSWORD));

        assertThatCode(() -> full(true).run(null)).doesNotThrowAnyException();

        assertThat(output.getAll()).contains("먼저 만들어");
        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("저장이 제약으로 실패했고 관리자도 없으면 fail-on-invalid=true는 실패한다(예외 원인 메시지 값 미노출)")
    void raceLost_noAdmin_failTrue(CapturedOutput output) {
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup " + PASSWORD));

        assertThatThrownBy(() -> full(true).run(null)).isInstanceOf(IllegalStateException.class)
                .satisfies(e -> {
                    assertNoSecrets(output, e);
                    assertThat(e.getCause()).isNull();
                });
    }

    @Test
    @DisplayName("저장이 제약으로 실패했고 관리자도 없으면 fail-on-invalid=false는 경고 후 기동한다")
    void raceLost_noAdmin_failFalse(CapturedOutput output) {
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatCode(() -> full(false).run(null)).doesNotThrowAnyException();

        assertNoSecrets(output, null);
    }

    @Test
    @DisplayName("트랜잭션 안 재확인에서 관리자가 이미 생겼으면 저장하지 않는다")
    void adminAppearedInsideTransaction() {
        when(userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN)).thenReturn(false, true);

        full(true).run(null);

        verify(userRepository, never()).saveAndFlush(any());
    }
}
