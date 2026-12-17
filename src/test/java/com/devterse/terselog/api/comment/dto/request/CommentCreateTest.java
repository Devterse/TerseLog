package com.devterse.terselog.api.comment.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CommentCreateTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("일반 내용이면 위반이 없다")
    void valid() {
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(
                CommentCreate.builder().content("열글자 이상의 댓글입니다").build());

        assertThat(v).isEmpty();
    }

    @Test
    @DisplayName("내용이 비어 있으면 content 위반이 난다")
    void blank() {
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(CommentCreate.builder().content("").build());

        assertThat(v).isNotEmpty();
        assertThat(v).allSatisfy(x -> assertThat(x.getPropertyPath().toString()).isEqualTo("content"));
    }

    @Test
    @DisplayName("내용이 null이면 content 위반이 난다")
    void nullContent() {
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(CommentCreate.builder().build());

        assertThat(v).isNotEmpty();
        assertThat(v).allSatisfy(x -> assertThat(x.getPropertyPath().toString()).isEqualTo("content"));
    }

    @Test
    @DisplayName("한 글자 댓글도 통과한다(최소 길이 제한 없음)")
    void oneCharacter() {
        assertThat(validator.validate(CommentCreate.builder().content("굿").build())).isEmpty();
    }

    @Test
    @DisplayName("공백만 있는 내용은 content 위반이 난다")
    void blankOnly() {
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(CommentCreate.builder().content("   ").build());

        assertThat(v).hasSize(1);
        assertThat(v.iterator().next().getPropertyPath().toString()).isEqualTo("content");
    }

    @Test
    @DisplayName("최대 길이를 넘으면 content 위반이 난다")
    void tooLong() {
        String content = "가".repeat(com.devterse.terselog.api.comment.entity.Comment.CONTENT_MAX_LENGTH + 1);
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(CommentCreate.builder().content(content).build());

        assertThat(v).hasSize(1);
        assertThat(v.iterator().next().getPropertyPath().toString()).isEqualTo("content");
    }

    @Test
    @DisplayName("password 관련 위반은 나오지 않는다")
    void noPasswordViolation() {
        Set<ConstraintViolation<CommentCreate>> v = validator.validate(CommentCreate.builder().content("").build());

        assertThat(v).noneMatch(x -> x.getPropertyPath().toString().toLowerCase().contains("password"));
    }
}
