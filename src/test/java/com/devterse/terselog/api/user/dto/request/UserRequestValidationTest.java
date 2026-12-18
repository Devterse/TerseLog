package com.devterse.terselog.api.user.dto.request;

import com.devterse.terselog.api.auth.dto.request.AccountChange;
import com.devterse.terselog.api.auth.dto.request.PasswordChange;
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
        return UserJoin.builder().username(username).email(email).nickname("닉네임").password(password).build();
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

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"user", "user_01", "abcdefghij0123456789"})
    @DisplayName("UserJoin 아이디는 영문 소문자·숫자·밑줄 4~20자면 통과한다")
    void join_usernameValid(String username) {
        // when, then
        assertThat(fields(join(username, "a@t.com", of(8)))).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"abc", "abcdefghij01234567890", "User", "us er", "user-1", "유저이름", "deleted-1"})
    @DisplayName("UserJoin 아이디가 3자·21자이거나 대문자·공백·하이픈·한글이 있으면 위반이다")
    void join_usernameInvalid(String username) {
        // when, then
        assertThat(fields(join(username, "a@t.com", of(8)))).containsExactly("username");
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"홍길동", "ab", "Nick01", "가나다라마바사아자차카타파하가나다라마바"})
    @DisplayName("닉네임은 한글·영문·숫자 2~20자면 통과한다")
    void nicknameValid(String nickname) {
        // when, then
        assertThat(fields(UserJoin.builder().username("user").email("a@t.com").nickname(nickname).password(of(8)).build())).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"a", "가나다라마바사아자차카타파하가나다라마바사", "닉 네임", "nick!", "ㄱㄴ", "deleted-1"})
    @DisplayName("닉네임이 1자·21자이거나 공백·특수문자·자모만 있으면 위반이다")
    void nicknameInvalid(String nickname) {
        // when, then
        assertThat(fields(UserJoin.builder().username("user").email("a@t.com").nickname(nickname).password(of(8)).build()))
                .containsExactly("nickname");
        assertThat(fields(UserEdit.builder().nickname(nickname).build()))
                .containsExactly("nickname");
    }

    @Test
    @DisplayName("UserJoin 필수값이 비면 위반")
    void join_blank() {
        assertThat(fields(join("", "", ""))).contains("username", "email", "password");
        assertThat(fields(join(null, null, null))).contains("username", "email", "password");
        assertThat(fields(UserJoin.builder().username("user").email("a@t.com").password(of(8)).build())).containsExactly("nickname");
    }

    @Test
    @DisplayName("AccountChange: 이메일 형식 오류·아이디 규칙 위반·현재 비밀번호 누락은 위반, 정상은 통과")
    void accountChange() {
        assertThat(fields(account("pw", "user", "a@t.com"))).isEmpty();
        assertThat(fields(account("pw", "user", "bad"))).containsExactly("email");
        assertThat(fields(account("pw", "u", "a@t.com"))).containsExactly("username");
        assertThat(fields(account("pw", "User01", "a@t.com"))).containsExactly("username");
        assertThat(fields(account("", "user", "a@t.com"))).containsExactly("currentPassword");
        assertThat(fields(account(null, "user", "a@t.com"))).containsExactly("currentPassword");
    }

    private static AccountChange account(String currentPassword, String username, String email) {
        return AccountChange.builder().currentPassword(currentPassword).username(username).email(email).build();
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {8, 64})
    @DisplayName("PasswordChange 새 비밀번호 8자·64자는 통과한다")
    void changePassword_valid(int len) {
        assertThat(fields(PasswordChange.builder().currentPassword("x").newPassword(of(len)).build())).isEmpty();
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {7, 65})
    @DisplayName("PasswordChange 새 비밀번호 7자·65자는 위반이다")
    void changePassword_invalid(int len) {
        assertThat(fields(PasswordChange.builder().currentPassword("x").newPassword(of(len)).build()))
                .containsExactly("newPassword");
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {1, 64})
    @DisplayName("PasswordChange 현재 비밀번호 64자 이하는 통과한다")
    void changePassword_currentValid(int len) {
        assertThat(fields(PasswordChange.builder().currentPassword(of(len)).newPassword(of(8)).build())).isEmpty();
    }

    @Test
    @DisplayName("PasswordChange 현재 비밀번호 65자는 위반이다(bcrypt 비용 증폭 방지)")
    void changePassword_currentTooLong() {
        assertThat(fields(PasswordChange.builder().currentPassword(of(65)).newPassword(of(8)).build()))
                .containsExactly("currentPassword");
    }

    private static final String KO23 = "가".repeat(23);

    private <T> Set<String> messages(T target) {
        return validator.validate(target).stream()
                .map(x -> x.getPropertyPath() + ":" + x.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName())
                .collect(java.util.stream.Collectors.toSet());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"가가가가가가가가가가가가가가가가가가가가가가가abc", "가가가가가가가가가가가가가가가가가가가가가가가가"})
    @DisplayName("비밀번호가 72바이트면 UserJoin·PasswordChange 모두 통과한다")
    void bcryptBytes_boundaryValid(String pw) {
        assertThat(pw.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(72);
        assertThat(fields(join("user", "a@t.com", pw))).isEmpty();
        assertThat(fields(PasswordChange.builder().currentPassword("x").newPassword(pw).build())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"가가가가가가가가가가가가가가가가가가가가가가가abcd", "가가가가가가가가가가가가가가가가가가가가가가가가가"})
    @DisplayName("비밀번호가 73바이트 이상이면 password·newPassword 위반이다")
    void bcryptBytes_boundaryInvalid(String pw) {
        assertThat(pw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isGreaterThan(72);
        assertThat(fields(join("user", "a@t.com", pw))).containsExactly("password");
        assertThat(fields(PasswordChange.builder().currentPassword("x").newPassword(pw).build()))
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
    @DisplayName("LoginRequest는 73바이트 이상이어도 64자 이하면 바이트 위반이 없다(길이 상한만 적용)")
    void authRequest_noByteLimit() {
        var req = com.devterse.terselog.api.auth.dto.request.LoginRequest.builder()
                .username("user").password(KO23 + "abcd").build();
        assertThat(req.getPassword().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isGreaterThan(72);
        assertThat(validator.validate(req)).isEmpty();
    }

    @Test
    @DisplayName("PasswordChange 현재 비밀번호는 길이 제한 없이 비어있지만 않으면 된다")
    void changePassword_currentNotBlank() {
        assertThat(fields(PasswordChange.builder().currentPassword("").newPassword(of(8)).build()))
                .containsExactly("currentPassword");
        assertThat(fields(PasswordChange.builder().currentPassword("short").newPassword(of(8)).build())).isEmpty();
    }

    @Test
    @DisplayName("익명화 이메일(deleted-{id})은 UserJoin·AccountChange 이메일 검증을 통과하지 못한다")
    void withdrawnEmail_failsEmailValidation() {
        assertThat(fields(join("user", "deleted-1", of(8)))).contains("email");
        assertThat(fields(account("pw", "user", "deleted-1"))).containsExactly("email");
    }
}
