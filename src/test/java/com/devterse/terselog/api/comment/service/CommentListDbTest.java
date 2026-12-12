package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.auth.security.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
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
 * 댓글 목록의 대댓글 수(replyCount)와 내 댓글 목록을 실제 JPA로 확인한다.
 * 로컬 MariaDB(test DB)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, CommentServiceImpl.class})
class CommentListDbTest {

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
                CommentCreate.builder().content("내용입니다 열글자 이상").parentId(parentId).build()).getId();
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
    @DisplayName("내 댓글 목록은 내가 쓴 댓글만 게시글 제목과 함께 최신순으로 주고, 삭제 표시된 댓글은 뺀다")
    void getMyComments() {
        // given
        Long softDeleted = add(author, null);
        add(other, softDeleted);                 // 대댓글이 있어 부모는 삭제 표시만 된다
        Long reply = add(author, softDeleted);
        add(other, null);
        TestAuth.login(author.getId(), Role.USER);
        commentService.delete(post.getId(), softDeleted);
        em.flush();
        em.clear();

        // when
        Page<MyCommentResponse> page = commentService.getMyComments(PageRequest.of(0, 10));

        // then
        assertThat(page.getTotalElements()).isEqualTo(1);
        MyCommentResponse mine = page.getContent().get(0);
        assertThat(mine.getId()).isEqualTo(reply);
        assertThat(mine.getPostId()).isEqualTo(post.getId());
        assertThat(mine.getPostTitle()).isEqualTo("글 제목");
        assertThat(mine.getParentId()).isEqualTo(softDeleted);
    }
}
