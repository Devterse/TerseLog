package com.devterse.terselog.api.user.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UserRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static String of(int n) {
        return "a".repeat(n);
    }

    private UserJoin join(String username, String email, String password) {
        return UserJoin.builder().username(username).email(email).password(password).build();
    }

    private <T> Set<String> fields(T target) {
        Set<ConstraintViolation<T>> v = validator.validate(target);
        return v.stream().map(x -> x.getPropertyPath().toString()).collect(java.util.stream.Collectors.toSet());
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {8, 64})
    @DisplayName("UserJoin 비밀번호 8자·64자는 통과한다")
    void join_passwordBoundaryValid(int len) {
        assertThat(fields(join("user", "a@t.com", of(len)))).isEmpty();
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {7, 65})
    @DisplayName("UserJoin 비밀번호 7자·65자는 위반이다")
    void join_passwordBoundaryInvalid(int len) {
        assertThat(fields(join("user", "a@t.com", of(len)))).containsExactly("password");
    }

    @Test
    @DisplayName("UserJoin 이메일 형식이 틀리면 email 위반")
    void join_invalidEmail() {
        assertThat(fields(join("user", "not-an-email", of(8)))).containsExactly("email");
    }

    @Test
    @DisplayName("UserJoin 이메일이 255자 초과면 email 위반")
    void join_emailTooLong() {
        String longEmail = of(250) + "@t.com";
        assertThat(fields(join("user", longEmail, of(8)))).contains("email");
    }

    @Test
    @DisplayName("UserJoin username 255자는 통과, 256자는 위반")
    void join_usernameBoundary() {
        assertThat(fields(join(of(255), "a@t.com", of(8)))).isEmpty();
        assertThat(fields(join(of(256), "a@t.com", of(8)))).containsExactly("username");
    }

    @Test
    @DisplayName("UserJoin 필수값이 비면 위반")
    void join_blank() {
        assertThat(fields(join("", "", ""))).contains("username", "email", "password");
        assertThat(fields(join(null, null, null))).contains("username", "email", "password");
    }

    @Test
    @DisplayName("UserEdit: 이메일 형식 오류와 username 256자는 위반, 정상은 통과")
    void edit() {
        assertThat(fields(UserEdit.builder().username("u").email("a@t.com").build())).isEmpty();
        assertThat(fields(UserEdit.builder().username("u").email("bad").build())).containsExactly("email");
        assertThat(fields(UserEdit.builder().username(of(256)).email("a@t.com").build())).containsExactly("username");
        assertThat(fields(UserEdit.builder().username(of(255)).email("a@t.com").build())).isEmpty();
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {8, 64})
    @DisplayName("ChangePassword 새 비밀번호 8자·64자는 통과한다")
    void changePassword_valid(int len) {
        assertThat(fields(ChangePassword.builder().currentPassword("x").newPassword(of(len)).build())).isEmpty();
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {7, 65})
    @DisplayName("ChangePassword 새 비밀번호 7자·65자는 위반이다")
    void changePassword_invalid(int len) {
        assertThat(fields(ChangePassword.builder().currentPassword("x").newPassword(of(len)).build()))
                .containsExactly("newPassword");
    }

    private static final String KO23 = "가".repeat(23);

    private <T> Set<String> messages(T target) {
        return validator.validate(target).stream()
                .map(x -> x.getPropertyPath() + ":" + x.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName())
                .collect(java.util.stream.Collectors.toSet());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"가가가가가가가가가가가가가가가가가가가가가가가abc", "가가가가가가가가가가가가가가가가가가가가가가가가"})
    @DisplayName("비밀번호가 72바이트면 UserJoin·ChangePassword 모두 통과한다")
    void bcryptBytes_boundaryValid(String pw) {
        assertThat(pw.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(72);
        assertThat(fields(join("user", "a@t.com", pw))).isEmpty();
        assertThat(fields(ChangePassword.builder().currentPassword("x").newPassword(pw).build())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"가가가가가가가가가가가가가가가가가가가가가가가abcd", "가가가가가가가가가가가가가가가가가가가가가가가가가"})
    @DisplayName("비밀번호가 73바이트 이상이면 password·newPassword 위반이다")
    void bcryptBytes_boundaryInvalid(String pw) {
        assertThat(pw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isGreaterThan(72);
        assertThat(fields(join("user", "a@t.com", pw))).containsExactly("password");
        assertThat(fields(ChangePassword.builder().currentPassword("x").newPassword(pw).build()))
                .containsExactly("newPassword");
    }

    @Test
    @DisplayName("null은 NotBlank만, 빈 문자열은 NotBlank와 Size만 위반이고 BcryptMaxBytes는 위반하지 않는다")
    void bcryptBytes_nullAndEmpty() {
        assertThat(messages(join("user", "a@t.com", null))).containsExactly("password:NotBlank");
        assertThat(messages(join("user", "a@t.com", "")))
                .doesNotContain("password:BcryptMaxBytes")
                .contains("password:NotBlank");
    }

    @Test
    @DisplayName("ASCII 73자는 Size와 BcryptMaxBytes가 모두 위반이다")
    void bcryptBytes_ascii73() {
        assertThat(messages(join("user", "a@t.com", of(73))))
                .containsExactlyInAnyOrder("password:Size", "password:BcryptMaxBytes");
    }

    @Test
    @DisplayName("AuthRequest는 73바이트 이상 비밀번호도 길이·바이트 위반이 없다")
    void authRequest_noByteLimit() {
        var req = com.devterse.terselog.api.auth.dto.request.AuthRequest.builder()
                .username("user").password(KO23 + "abcd" + of(100)).build();
        assertThat(validator.validate(req)).isEmpty();
    }

    @Test
    @DisplayName("ChangePassword 현재 비밀번호는 길이 제한 없이 비어있지만 않으면 된다")
    void changePassword_currentNotBlank() {
        assertThat(fields(ChangePassword.builder().currentPassword("").newPassword(of(8)).build()))
                .containsExactly("currentPassword");
        assertThat(fields(ChangePassword.builder().currentPassword("short").newPassword(of(8)).build())).isEmpty();
    }
}
