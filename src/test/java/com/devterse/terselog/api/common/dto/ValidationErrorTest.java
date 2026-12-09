package com.devterse.terselog.api.common.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.validation.FieldError;

import static org.assertj.core.api.Assertions.assertThat;

class ValidationErrorTest {

    @Test
    @DisplayName("바인딩 실패 FieldError는 고정 메시지로 바꾸고 내부 클래스명을 숨긴다")
    void bindingFailure_fixedMessage() {
        // given
        FieldError error = new FieldError("req", "page", "abc", true, new String[]{"typeMismatch"}, null,
                "Failed to convert value of type 'java.lang.String' to required type 'int'");

        // when
        ValidationError result = ValidationError.of(error);

        // then
        assertThat(result.getField()).isEqualTo("page");
        assertThat(result.getMessage()).isEqualTo(ValidationError.BINDING_FAILURE_MESSAGE)
                .doesNotContain("java.lang");
    }

    @Test
    @DisplayName("일반 제약 위반은 defaultMessage를 그대로 쓴다")
    void constraintViolation_defaultMessage() {
        FieldError error = new FieldError("req", "name", "이름은 필수입니다");

        ValidationError result = ValidationError.of(error);

        assertThat(result.getField()).isEqualTo("name");
        assertThat(result.getMessage()).isEqualTo("이름은 필수입니다");
    }
}
