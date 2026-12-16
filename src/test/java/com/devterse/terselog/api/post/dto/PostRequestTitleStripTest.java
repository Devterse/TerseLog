package com.devterse.terselog.api.post.dto;

import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostRequestTitleStripTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("게시글 등록·수정 요청의 제목은 앞뒤 공백을 지우고, 본문은 그대로 둔다")
    void title_stripped_contentKept() {
        // when
        PostCreate create = PostCreate.builder().title("  제목 ").content("  들여쓴 본문\n").build();
        PostEdit edit = PostEdit.builder().title("\t제목\n").content(" 본문").boardId(1L).build();

        // then
        assertThat(create.getTitle()).isEqualTo("제목");
        assertThat(create.getContent()).isEqualTo("  들여쓴 본문\n");
        assertThat(edit.getTitle()).isEqualTo("제목");
        assertThat(edit.getContent()).isEqualTo(" 본문");
    }

    @Test
    @DisplayName("공백만 있는 제목은 지운 뒤 빈 값이 되어 '제목을 입력해주세요.'로 막힌다")
    void blankTitle_rejectedWithKoreanMessage() {
        // when
        var violations = validator.validate(PostCreate.builder().title("   ").content("본문").build());

        // then
        assertThat(violations).extracting(v -> v.getPropertyPath().toString(), v -> v.getMessage())
                .containsExactly(org.assertj.core.groups.Tuple.tuple("title", "제목을 입력해주세요."));
    }
}
