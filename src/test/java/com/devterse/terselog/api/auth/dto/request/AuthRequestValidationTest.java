package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<String> fields(AuthRequest r) {
        return validator.validate(r).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("최대 길이까지는 통과하고 형식(패턴)은 검증하지 않는다")
    void withinLimit() {
        assertThat(fields(new AuthRequest("A".repeat(User.USERNAME_MAX_LENGTH), "p".repeat(User.PASSWORD_MAX_LENGTH)))).isEmpty();
        assertThat(fields(new AuthRequest("Legacy-User!", "short"))).isEmpty();
    }

    @Test
    @DisplayName("username·password가 최대 길이를 넘으면 검증 실패")
    void overLimit() {
        assertThat(fields(new AuthRequest("a".repeat(User.USERNAME_MAX_LENGTH + 1), "pw"))).containsExactly("username");
        assertThat(fields(new AuthRequest("alice", "p".repeat(User.PASSWORD_MAX_LENGTH + 1)))).containsExactly("password");
    }

    @Test
    @DisplayName("빈 값은 검증 실패")
    void blank() {
        assertThat(fields(new AuthRequest(" ", ""))).containsExactlyInAnyOrder("username", "password");
    }
}
