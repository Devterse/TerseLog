package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.dto.response.AdjacentPostsResponse;
import com.devterse.terselog.api.post.dto.response.PostLinkResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 이전 글·다음 글이 최근순 목록과 같은 순서로 이어지는지 실제 DB로 확인한다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class AdjacentPostsDbTest {

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired PostRepository postRepository;

    User user;
    Board board;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        board = newBoard();
    }

    private Board newBoard() {
        Board created = Board.builder().name("b" + UUID.randomUUID()).description("d").build();
        em.persist(created);
        return created;
    }

    private Long save(Board target, String title, String createAt, PostVisibility visibility) {
        Post post = Post.builder().title(title).content("c").board(target).user(user).visibility(visibility).build();
        em.persist(post);
        em.flush();
        jdbc.update("UPDATE tb_post SET create_at = ? WHERE id = ?", createAt, post.getId());
        return post.getId();
    }

    private Long save(String title, String createAt) {
        return save(board, title, createAt, PostVisibility.PUBLIC);
    }

    private void assertAdjacent(Long id, Long viewerId, String previous, String next) {
        em.clear();
        AdjacentPostsResponse adjacent = postRepository.findAdjacent(id, viewerId).orElseThrow();
        assertThat(titleOf(adjacent.getPrevious())).as("이전 글").isEqualTo(previous);
        assertThat(titleOf(adjacent.getNext())).as("다음 글").isEqualTo(next);
    }

    private static String titleOf(PostLinkResponse link) {
        return link == null ? null : link.getTitle();
    }

    @Test
    @DisplayName("id가 아니라 쓴 시각 순서로 잇고, 양 끝은 null이다")
    void ordersByCreatedTime() {
        Long newest = save("새 글", "2026-01-03 00:00:00");
        Long oldest = save("옛 글", "2026-01-01 00:00:00");
        Long middle = save("가운데", "2026-01-02 00:00:00");

        assertAdjacent(middle, null, "옛 글", "새 글");
        assertAdjacent(oldest, null, null, "가운데");
        assertAdjacent(newest, null, "가운데", null);
    }

    @Test
    @DisplayName("같은 시각에 쓴 글은 id 순서로 이어 빠지거나 맴돌지 않는다")
    void sameTimeUsesId() {
        Long a = save("가", "2026-01-01 00:00:00.123456");
        Long b = save("나", "2026-01-01 00:00:00.123456");
        Long c = save("다", "2026-01-01 00:00:00.123456");

        assertAdjacent(a, null, null, "나");
        assertAdjacent(b, null, "가", "다");
        assertAdjacent(c, null, "나", null);
    }

    @Test
    @DisplayName("다른 게시판 글은 잇지 않고, 나만 보기 글은 작성자에게만 잇는다")
    void skipsOtherBoardsAndPrivate() {
        Long first = save("첫 글", "2026-01-01 00:00:00");
        save(board, "비밀", "2026-01-02 00:00:00", PostVisibility.PRIVATE);
        save(newBoard(), "다른 게시판", "2026-01-02 12:00:00", PostVisibility.PUBLIC);
        Long last = save("끝 글", "2026-01-03 00:00:00");

        assertAdjacent(first, null, null, "끝 글");
        assertAdjacent(last, null, "첫 글", null);
        assertAdjacent(first, user.getId(), null, "비밀");
        assertAdjacent(last, user.getId(), "비밀", null);
    }
}
