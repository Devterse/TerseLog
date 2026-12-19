package com.devterse.terselog.api.post.entity;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Post가 content를 바꿀 때마다 preview를 함께 계산하는지 확인한다. */
class PostPreviewColumnTest {

    private final Board board = Board.builder().name("b").description("d").build();
    private final User user = User.builder().username("user").email("a@t.com").nickname("닉네임").password("pw").build();

    @Test
    @DisplayName("생성하면 본문에서 계산한 미리보기가 들어간다")
    void builder_computesPreview() {
        Post post = Post.builder().title("t").content("# 제목\n\n**본문**").board(board).user(user).build();

        assertThat(post.getPreview()).isEqualTo("제목 본문");
    }

    @Test
    @DisplayName("수정하면 본문과 함께 미리보기가 바뀐다")
    void edit_recomputesPreview() {
        Post post = Post.builder().title("t").content("처음 글").board(board).user(user).build();

        post.edit("t2", "> 바뀐 글", board);

        assertThat(post.getContent()).isEqualTo("> 바뀐 글");
        assertThat(post.getPreview()).isEqualTo("바뀐 글");
    }

    @Test
    @DisplayName("이미지·코드 블록뿐인 본문의 미리보기는 빈 문자열이다(null이 아니다)")
    void imageOnly_emptyPreview() {
        Post post = Post.builder().title("t").content("![a](https://x.com/a.png)").board(board).user(user).build();

        assertThat(post.getPreview()).isEmpty();
    }
}
