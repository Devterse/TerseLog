package com.devterse.terselog.api.comment.service;

import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 댓글 목록의 대댓글 수(replyCount)를 실제 JPA로 확인한다.
 * 테스트 전용 MariaDB(TestContainers)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, CommentService.class})
class CommentListDbTest {

    @MockitoBean CommentCreateRateLimiter commentCreateRateLimiter;   // Redis 없이 실행(등록 횟수 제한은 단위 테스트로 확인)

    @Autowired EntityManager em;
    @Autowired CommentService commentService;

    Post post;
    User author;
    User other;

    @BeforeEach
    void setUp() {
        author = newUser();
        other = newUser();
        Board board = Board.builder().name("b").description("d").build();
        em.persist(board);
        post = Post.builder().title("글 제목").content("c").board(board).user(author).build();
        em.persist(post);
        em.flush();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().username("t" + u).email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
    }

    private Long add(User writer, Long parentId) {
        TestAuth.login(writer.getId(), Role.USER);
        return commentService.addComment(post.getId(),
                CommentCreate.builder().content("내용입니다 열글자 이상").parentId(parentId).build());
    }

    @Test
    @DisplayName("댓글 목록은 부모 댓글마다 대댓글 수를 준다(대댓글이 없으면 0)")
    void getParentComments_replyCount() {
        // given
        Long withReplies = add(author, null);
        add(other, withReplies);
        add(author, withReplies);
        Long noReplies = add(other, null);
        em.clear();

        // when
        Page<CommentResponse> page = commentService.getParentComments(post.getId(), PageRequest.of(0, 10));

        // then
        assertThat(page.getContent())
                .extracting(CommentResponse::getId, CommentResponse::getReplyCount)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(withReplies, 2L),
                        org.assertj.core.groups.Tuple.tuple(noReplies, 0L));
    }

    @Test
    @DisplayName("댓글·대댓글 목록 프로젝션은 엔티티 변환과 같은 값이고, 작성자 엔티티·roles 추가 조회 없이 읽는다")
    void list_projection_sameAsEntity_noExtraQueries() {
        // given
        Long parentId = add(author, null);
        Long replyId = add(other, parentId);
        em.flush();
        em.clear();
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        // when
        CommentResponse parent = commentService.getParentComments(post.getId(), PageRequest.of(0, 10)).getContent().get(0);
        CommentResponse reply = commentService.getReplies(post.getId(), parentId, PageRequest.of(0, 10)).getContent().get(0);

        // then: 게시글 존재 확인 + 목록 + 대댓글 수 / 댓글 존재 확인 + 목록. 한 페이지라 count 쿼리는 생략되고 roles 조회는 없다
        assertThat(stats.getPrepareStatementCount()).isEqualTo(5);
        em.clear();
        assertThat(parent).usingRecursiveComparison()
                .isEqualTo(expected(em.find(Comment.class, parentId)).withReplyCount(1));
        assertThat(reply).usingRecursiveComparison()
                .isEqualTo(expected(em.find(Comment.class, replyId)));
        assertThat(parent.getParentId()).isNull();
        assertThat(reply.getParentId()).isEqualTo(parentId);
        assertThat(reply.getUser().getNickname()).isEqualTo(other.getNickname());
    }

    // 엔티티로 기대 응답을 만든다(목록 쿼리 프로젝션과 같은 값)
    private static CommentResponse expected(Comment c) {
        return new CommentResponse(c.getId(), c.getPost().getId(), c.getParent() == null ? null : c.getParent().getId(),
                c.getContent(), c.isDeleted(), c.getUser().getId(), c.getUser().getNickname(), c.getUser().isDeleted(),
                c.getCreateAt(), c.getUpdateAt());
    }
}
