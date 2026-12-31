package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.PostResponses;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 게시글 조회 프로젝션(findDetailById)이 엔티티 변환과 같은 값을 쿼리 한 번으로 읽는지 확인. 테스트 전용 MariaDB 필요, 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostDetailProjectionDbTest {

    @Autowired EntityManager em;
    @Autowired PostRepository postRepository;

    @Test
    @DisplayName("게시글 조회는 쿼리 한 번(roles 추가 조회 없음)으로 엔티티 변환과 같은 응답을 만든다")
    void detail_sameAsEntityConversion_singleQuery() {
        // given
        String u = UUID.randomUUID().toString().substring(0, 8);
        User user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u)
                .password("pw").roles(Set.of(Role.USER)).build());
        Board board = Board.builder().name("board" + u).description("desc")
                .writePermission(BoardWritePermission.ADMIN).icon(BoardIcon.BOOK).build();
        em.persist(board);
        Post post = Post.builder().title("제목").content("본문 전체").board(board).user(user).build();
        em.persist(post);
        em.flush();
        em.clear();
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        // when
        PostResponse detail = postRepository.findDetailById(post.getId(), null).orElseThrow();

        // then
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        em.clear();
        PostResponse expected = PostResponses.detail(em.find(Post.class, post.getId()));
        assertThat(detail).usingRecursiveComparison().isEqualTo(expected);
        assertThat(detail.getBoard().getWritePermission()).isEqualTo(BoardWritePermission.ADMIN);
        assertThat(detail.getBoard().getIcon()).isEqualTo(BoardIcon.BOOK);
        assertThat(detail.getUser().getNickname()).isEqualTo("n" + u);
    }

    @Test
    @DisplayName("없는 게시글이면 빈 값이다")
    void detail_notFound() {
        assertThat(postRepository.findDetailById(Long.MAX_VALUE, null)).isEmpty();
    }
}
