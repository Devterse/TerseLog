package com.devterse.terselog.api.post.dto;

import com.devterse.terselog.api.board.dto.request.BoardCreate;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class SizeValidationTest {

    Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static String s(int n) {
        return "a".repeat(n);
    }

    private <T> Set<String> fields(T o) {
        return validator.validate(o).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("PostCreate title 255자는 통과, 256자는 title 위반")
    void postCreate_title() {
        assertThat(fields(PostCreate.builder().title(s(255)).content("c").build())).isEmpty();
        assertThat(fields(PostCreate.builder().title(s(256)).content("c").build())).containsExactly("title");
    }

    @Test
    @DisplayName("PostEdit title 255자는 통과, 256자는 title 위반")
    void postEdit_title() {
        assertThat(fields(PostEdit.builder().title(s(255)).content("c").boardId(1L).build())).isEmpty();
        assertThat(fields(PostEdit.builder().title(s(256)).content("c").boardId(1L).build())).containsExactly("title");
    }

    @Test
    @DisplayName("BoardCreate name·description 255자는 통과, 256자는 각각 위반")
    void boardCreate() {
        assertThat(fields(BoardCreate.builder().name(s(255)).description(s(255)).build())).isEmpty();
        assertThat(fields(BoardCreate.builder().name(s(256)).description("d").build())).containsExactly("name");
        assertThat(fields(BoardCreate.builder().name("n").description(s(256)).build())).containsExactly("description");
    }

    @Test
    @DisplayName("BoardEdit name·description 255자는 통과, 256자는 각각 위반")
    void boardEdit() {
        assertThat(fields(BoardEdit.builder().writePermission(BoardWritePermission.MEMBER).name(s(255)).description(s(255)).build())).isEmpty();
        assertThat(fields(BoardEdit.builder().writePermission(BoardWritePermission.MEMBER).name(s(256)).description("d").build())).containsExactly("name");
        assertThat(fields(BoardEdit.builder().writePermission(BoardWritePermission.MEMBER).name("n").description(s(256)).build())).containsExactly("description");
    }

    @Test
    @DisplayName("Post content 10000자는 통과, 10001자는 content 위반 (Create/Edit)")
    void postContent() {
        int max = com.devterse.terselog.api.post.entity.Post.CONTENT_MAX_LENGTH;
        assertThat(fields(PostCreate.builder().title("t").content(s(max)).build())).isEmpty();
        assertThat(fields(PostCreate.builder().title("t").content(s(max + 1)).build())).containsExactly("content");
        assertThat(fields(PostEdit.builder().title("t").content(s(max)).boardId(1L).build())).isEmpty();
        assertThat(fields(PostEdit.builder().title("t").content(s(max + 1)).boardId(1L).build())).containsExactly("content");
    }

    @Test
    @DisplayName("Comment content 10자·1000자는 통과, 9자·1001자는 content 위반하며 메시지에 범위가 들어간다 (Create/Edit)")
    void commentContent() {
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentCreate.builder().content(s(10)).build())).isEmpty();
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentCreate.builder().content(s(1000)).build())).isEmpty();
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentCreate.builder().content(s(9)).build())).containsExactly("content");
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentCreate.builder().content(s(1001)).build())).containsExactly("content");
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentEdit.builder().content(s(1000)).build())).isEmpty();
        assertThat(fields(com.devterse.terselog.api.comment.dto.request.CommentEdit.builder().content(s(1001)).build())).containsExactly("content");
        assertThat(validator.validate(com.devterse.terselog.api.comment.dto.request.CommentEdit.builder().content(s(9)).build()))
                .singleElement().extracting(ConstraintViolation::getMessage).isEqualTo("내용은 10~1000자까지 입력해주세요.");
    }

    @Test
    @DisplayName("ChatRoomCreate name 255자는 통과, 256자는 name 위반")
    void chatRoomName() {
        int max = com.devterse.terselog.api.chat.entity.ChatRoom.NAME_MAX_LENGTH;
        assertThat(fields(com.devterse.terselog.api.chat.dto.request.ChatRoomCreate.builder().name(s(max)).build())).isEmpty();
        assertThat(fields(com.devterse.terselog.api.chat.dto.request.ChatRoomCreate.builder().name(s(max + 1)).build())).containsExactly("name");
    }
}
