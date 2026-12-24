package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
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
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 검색어 앞뒤 공백 제거가 실제 목록 쿼리 결과에 반영되는지 확인한다. 테스트 전용 MariaDB 필요, 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostListKeywordTrimDbTest {

    @Autowired EntityManager em;
    @Autowired PostRepository postRepository;

    Board board;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = em.merge(User.builder().username("t" + u).email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        board = Board.builder().name("b" + u).description("d").build();
        em.persist(board);
        for (String title : List.of("apple pie", "banana", "cherry")) {
            em.persist(Post.builder().title(title).content("c").board(board).user(user).build());
        }
        em.flush();
        em.clear();
    }

    private List<String> titles(String keyword) {
        PostSearch search = PostSearch.builder().keyValue(keyword).build();
        return postRepository.getList(board.getId(), search, PageRequest.of(0, 10))
                .getContent().stream().map(PostSummaryResponse::getTitle).toList();
    }

    @Test
    @DisplayName("공백만 있는 검색어는 검색 조건 없이 전체 목록을 반환한다")
    void blankKeyword_returnsAll() {
        assertThat(titles("   ")).containsExactlyInAnyOrder("apple pie", "banana", "cherry");
    }

    @Test
    @DisplayName("앞뒤 공백이 붙은 검색어는 공백 없는 검색어와 같은 결과다")
    void paddedKeyword_sameAsTrimmed() {
        assertThat(titles("  banana \t")).containsExactly("banana").isEqualTo(titles("banana"));
        assertThat(titles(" pie ")).containsExactly("apple pie");
    }
}
