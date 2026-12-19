package com.devterse.terselog.api.post.dto;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.preview.PostPreview;
import com.devterse.terselog.api.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostSummaryPreviewTest {

    private String preview(String content) {
        User user = User.builder().username("user").email("a@t.com").nickname("닉네임").password("pw").build();
        Board board = Board.builder().name("b").description("d").build();
        return PostSummaryResponse.of(Post.builder().title("t").content(content).board(board).user(user).build()).getPreview();
    }

    @Test
    @DisplayName("미리보기는 앞 100자까지만 담는다")
    void preview_truncates() {
        // when
        String preview = preview("가".repeat(150));

        // then
        assertThat(preview).hasSize(PostPreview.MAX_LENGTH);
    }

    @Test
    @DisplayName("짧은 본문은 그대로 담고, 줄바꿈과 연속 공백은 한 칸으로 줄인다")
    void preview_normalizesWhitespace() {
        // when, then
        assertThat(preview("  첫 줄\n\n둘째   줄\t끝  ")).isEqualTo("첫 줄 둘째 줄 끝");
    }

    @Test
    @DisplayName("이모지가 경계에 걸려도 반으로 잘리지 않는다(코드 포인트 기준)")
    void preview_keepsSurrogatePairs() {
        // given
        String content = "a".repeat(99) + "😀😀";

        // when
        String preview = preview(content);

        // then
        assertThat(preview).isEqualTo("a".repeat(99) + "😀");
        assertThat(preview.codePointCount(0, preview.length())).isEqualTo(PostPreview.MAX_LENGTH);
    }
}
