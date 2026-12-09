package com.devterse.terselog.api.post.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorExposureTest {

    ObjectMapper om = new ObjectMapper();

    private Post newPost(User user) {
        Board board = Board.builder().name("b").description("d").build();
        ReflectionTestUtils.setField(board, "id", 1L);
        Post post = Post.builder().title("t").content("c").board(board).user(user).build();
        ReflectionTestUtils.setField(post, "id", 100L);
        return post;
    }

    private User newUser() {
        User u = User.builder().username("writer").email("secret@a.com").password("pw").roles(Set.of(Role.ADMIN)).build();
        ReflectionTestUtils.setField(u, "id", 7L);
        return u;
    }

    private void assertOnlyIdAndUsername(JsonNode user) {
        assertThat(user.get("id").asLong()).isEqualTo(7L);
        assertThat(user.get("username").asText()).isEqualTo("writer");
        assertThat(user.has("email")).isFalse();
        assertThat(user.has("roles")).isFalse();
        assertThat(user.has("password")).isFalse();
        assertThat(user.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("PostResponse JSON의 user에는 id와 username만 있다")
    void postResponse_user() throws Exception {
        // given
        PostResponse response = PostResponse.of(newPost(newUser()));

        // when
        String json = om.writeValueAsString(response);

        // then
        assertOnlyIdAndUsername(om.readTree(json).get("user"));
        assertThat(json).doesNotContain("secret@a.com");
    }

    @Test
    @DisplayName("CommentResponse JSON의 user에는 id와 username만 있다")
    void commentResponse_user() throws Exception {
        // given
        User user = newUser();
        Comment comment = Comment.builder().post(newPost(user)).content("내용").user(user).build();
        ReflectionTestUtils.setField(comment, "id", 1000L);

        // when
        String json = om.writeValueAsString(CommentResponse.of(comment));

        // then
        assertOnlyIdAndUsername(om.readTree(json).get("user"));
        assertThat(json).doesNotContain("secret@a.com");
    }
}
