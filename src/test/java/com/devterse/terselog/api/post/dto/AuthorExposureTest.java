package com.devterse.terselog.api.post.dto;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.PostResponses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorExposureTest {

    // Spring Boot 기본 설정과 같게 시각을 ISO 문자열로 직렬화한다
    ObjectMapper om = JsonMapper.builder().findAndAddModules()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    private Post newPost(User user) {
        Board board = Board.builder().name("b").description("d").build();
        ReflectionTestUtils.setField(board, "id", 1L);
        Post post = Post.builder().title("t").content("c").board(board).user(user).build();
        ReflectionTestUtils.setField(post, "id", 100L);
        return post;
    }

    private User newUser() {
        User u = User.builder().email("secret@a.com").nickname("작가").password("pw").roles(Set.of(Role.ADMIN)).build();
        ReflectionTestUtils.setField(u, "id", 7L);
        return u;
    }

    private void assertOnlyIdAndNickname(JsonNode user) {
        assertThat(user.get("id").asLong()).isEqualTo(7L);
        assertThat(user.get("nickname").asString()).isEqualTo("작가");
        assertThat(user.has("username")).isFalse();   // 로그인 아이디는 없앴다
        assertThat(user.has("email")).isFalse();
        assertThat(user.has("roles")).isFalse();
        assertThat(user.has("password")).isFalse();
        assertThat(user.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("PostResponse JSON의 user에는 id와 닉네임만 있고 이메일은 없다")
    void postResponse_user() throws Exception {
        // given
        PostResponse response = PostResponses.detail(newPost(newUser()));

        // when
        String json = om.writeValueAsString(response);

        // then
        assertOnlyIdAndNickname(om.readTree(json).get("user"));
        assertThat(json).doesNotContain("secret@a.com").doesNotContain("writer");
    }

    @Test
    @DisplayName("CommentResponse JSON의 user에는 id와 닉네임만 있고 이메일은 없다")
    void commentResponse_user() throws Exception {
        // given
        User user = newUser();
        Comment comment = Comment.builder().post(newPost(user)).content("내용").user(user).build();
        ReflectionTestUtils.setField(comment, "id", 1000L);

        // when
        java.time.LocalDateTime at = java.time.LocalDateTime.of(2026, 1, 1, 0, 0);
        CommentResponse response = new CommentResponse(comment.getId(), null, null, comment.getContent(), false,
                user.getId(), user.getNickname(), false, at, at);
        String json = om.writeValueAsString(response);

        // then
        assertOnlyIdAndNickname(om.readTree(json).get("user"));
        assertThat(json).doesNotContain("secret@a.com").doesNotContain("writer");
    }

    @Test
    @DisplayName("PostSummaryResponse JSON에는 본문이 없고 미리보기·작성일과 닉네임만 있다")
    void postSummaryResponse() throws Exception {
        // given
        Post post = newPost(newUser());
        ReflectionTestUtils.setField(post, "createAt", java.time.LocalDateTime.of(2026, 12, 11, 10, 0));

        // when
        JsonNode node = om.readTree(om.writeValueAsString(PostResponses.summary(post)));

        // then
        assertThat(node.has("content")).isFalse();
        assertThat(node.get("preview").asString()).isEqualTo("c");
        assertThat(node.get("createAt").asString()).isEqualTo("2026-12-11T10:00:00Z");   // DB의 UTC 시각에 UTC 표시(Z)를 붙인다
        assertOnlyIdAndNickname(node.get("user"));
    }

    @Test
    @DisplayName("탈퇴한 작성자는 익명화된 값 대신 \"탈퇴한 회원\"으로 보인다")
    void withdrawnAuthor() throws Exception {
        // given
        User user = newUser();
        user.withdraw();

        // when
        JsonNode author = om.readTree(om.writeValueAsString(PostResponses.detail(newPost(user)))).get("user");

        // then
        assertThat(author.get("nickname").asString()).isEqualTo(User.WITHDRAWN_DISPLAY_NAME);
    }
}
