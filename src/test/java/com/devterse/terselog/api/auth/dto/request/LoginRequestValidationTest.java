package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.constants.PasswordPolicy;
import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class LoginRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<String> fields(LoginRequest r) {
        return validator.validate(r).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("최대 길이까지는 통과하고 이메일 형식은 검증하지 않는다")
    void withinLimit() {
        assertThat(fields(new LoginRequest("A".repeat(User.EMAIL_MAX_LENGTH), "p".repeat(PasswordPolicy.MAX_LENGTH)))).isEmpty();
        assertThat(fields(new LoginRequest("Legacy-User!", "short"))).isEmpty();
    }

    @Test
    @DisplayName("이메일·비밀번호가 최대 길이를 넘으면 검증 실패")
    void overLimit() {
        assertThat(fields(new LoginRequest("a".repeat(User.EMAIL_MAX_LENGTH + 1), "pw"))).containsExactly("email");
        assertThat(fields(new LoginRequest("alice", "p".repeat(PasswordPolicy.MAX_LENGTH + 1)))).containsExactly("password");
    }

    @Test
    @DisplayName("이메일 앞뒤 공백은 지운다(붙여넣기로 들어간 공백 때문에 로그인이 실패하지 않게)")
    void stripsEmail() {
        assertThat(new LoginRequest(" a@t.com ", "pw").getEmail()).isEqualTo("a@t.com");
    }

    @Test
    @DisplayName("빈 값은 검증 실패")
    void blank() {
        assertThat(fields(new LoginRequest(" ", ""))).containsExactlyInAnyOrder("email", "password");
    }
}
