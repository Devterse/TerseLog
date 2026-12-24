package com.devterse.terselog.api.auth.dto.request;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OneTimeTokenConfirmValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private static final String PASSWORD = "password123";

    @Test
    @DisplayName("일회용 토큰 최대 길이는 100자다")
    void maxLength() {
        assertThat(AuthConstants.ONE_TIME_TOKEN_MAX_LENGTH).isEqualTo(100);
    }

    @Test
    @DisplayName("이메일 인증 확인: 토큰 100자는 통과, 101자는 token 검증 실패")
    void emailVerificationConfirm() {
        assertThat(validator.validate(new EmailVerificationConfirm("t".repeat(100)))).isEmpty();
        assertThat(validator.validate(new EmailVerificationConfirm("t".repeat(101))))
                .extracting(v -> v.getPropertyPath().toString()).containsExactly("token");
    }

    @Test
    @DisplayName("비밀번호 재설정 확인: 토큰 100자는 통과, 101자는 token 검증 실패")
    void passwordResetConfirm() {
        assertThat(validator.validate(new PasswordResetConfirm("t".repeat(100), PASSWORD))).isEmpty();
        assertThat(validator.validate(new PasswordResetConfirm("t".repeat(101), PASSWORD)))
                .extracting(v -> v.getPropertyPath().toString()).containsExactly("token");
    }
}
