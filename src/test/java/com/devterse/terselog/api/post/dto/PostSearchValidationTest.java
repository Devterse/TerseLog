package com.devterse.terselog.api.post.dto;

import com.devterse.terselog.api.post.dto.request.PostSearch;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostSearchValidationTest {

    Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("검색어 100자는 통과, 101자는 keyValue 위반, 없으면 통과")
    void keyValueLength() {
        assertThat(validator.validate(PostSearch.builder().keyValue("a".repeat(PostSearch.KEYWORD_MAX_LENGTH)).build())).isEmpty();
        assertThat(validator.validate(PostSearch.builder().keyValue(null).build())).isEmpty();
        var violations = validator.validate(PostSearch.builder().keyValue("a".repeat(PostSearch.KEYWORD_MAX_LENGTH + 1)).build());
        assertThat(violations).extracting(v -> v.getPropertyPath().toString()).containsExactly("keyValue");
    }
}
