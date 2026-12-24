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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 댓글 소프트 삭제를 실제 JPA(orphanRemoval, 벌크 UPDATE의 flush·clear)로 확인한다.
 * 테스트 전용 MariaDB(TestContainers)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, CommentService.class})
class CommentSoftDeleteDbTest {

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
        post = Post.builder().title("t").content("c").board(board).user(author).build();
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

    private Comment find(Long id) {
        em.clear();
        return em.find(Comment.class, id);
    }

    private int commentCnt() {
        em.clear();
        return em.find(Post.class, post.getId()).getCommentCnt();
    }

    @Test
    @DisplayName("대댓글이 있는 부모를 지우면 삭제 표시만 되고 다른 사람의 대댓글은 남는다")
    void deleteParentWithReplies_softDeletes() {
        // given
        Long parentId = add(author, null);
        Long replyId = add(other, parentId);

        // when
        TestAuth.login(author.getId(), Role.USER);
        commentService.delete(post.getId(), parentId);

        // then
        Comment parent = find(parentId);
        assertThat(parent).isNotNull();
        assertThat(parent.isDeleted()).isTrue();
        assertThat(parent.getContent()).isEmpty();
        assertThat(find(replyId)).isNotNull();
        assertThat(commentCnt()).isEqualTo(1);

        CommentResponse shown = commentService.getParentComments(post.getId(), PageRequest.of(0, 10)).getContent().get(0);
        assertThat(shown.isDeleted()).isTrue();
        assertThat(shown.getContent()).isEqualTo(Comment.DELETED_CONTENT);
        assertThat(shown.getUser()).isNull();
    }

    @Test
    @DisplayName("삭제 표시된 부모의 마지막 대댓글을 지우면 부모 행도 지워진다")
    void deleteLastReplyOfDeletedParent_removesParent() {
        // given
        Long parentId = add(author, null);
        Long replyId = add(other, parentId);
        TestAuth.login(author.getId(), Role.USER);
        commentService.delete(post.getId(), parentId);

        // when
        TestAuth.login(other.getId(), Role.USER);
        commentService.delete(post.getId(), replyId);

        // then
        assertThat(find(replyId)).isNull();
        assertThat(find(parentId)).isNull();
        assertThat(commentCnt()).isZero();
    }

    @Test
    @DisplayName("삭제되지 않은 부모의 대댓글을 지우면 대댓글만 지워진다")
    void deleteReply_keepsParent() {
        // given
        Long parentId = add(author, null);
        Long replyId = add(other, parentId);

        // when
        TestAuth.login(other.getId(), Role.USER);
        commentService.delete(post.getId(), replyId);

        // then
        assertThat(find(replyId)).isNull();
        assertThat(find(parentId)).isNotNull();
        assertThat(find(parentId).isDeleted()).isFalse();
        assertThat(commentCnt()).isEqualTo(1);
    }

    @Test
    @DisplayName("대댓글 목록은 오래된 순으로 조회된다")
    void replies_oldestFirst() {
        // given
        Long parentId = add(author, null);
        Long first = add(other, parentId);
        Long second = add(author, parentId);
        Long third = add(other, parentId);
        em.flush();
        em.clear();

        // when
        var replies = commentService.getReplies(post.getId(), parentId, PageRequest.of(0, 10)).getContent();

        // then
        assertThat(replies).extracting(CommentResponse::getId).containsExactly(first, second, third);
    }

    @Test
    @DisplayName("삭제 표시된 부모에 대댓글이 둘이면 하나를 지워도 부모는 남고, 마지막을 지우면 부모도 지워지며 댓글 수가 맞는다")
    void deleteRepliesOfDeletedParent_oneByOne() {
        // given
        Long parentId = add(author, null);
        Long reply1 = add(other, parentId);
        Long reply2 = add(other, parentId);
        TestAuth.login(author.getId(), Role.USER);
        commentService.delete(post.getId(), parentId);
        assertThat(commentCnt()).isEqualTo(2);   // 삭제 표시된 부모는 세지 않는다

        // when: 첫 대댓글 삭제
        TestAuth.login(other.getId(), Role.USER);
        commentService.delete(post.getId(), reply1);

        // then: 부모 유지
        assertThat(find(reply1)).isNull();
        assertThat(find(parentId)).isNotNull();
        assertThat(find(parentId).isDeleted()).isTrue();
        assertThat(commentCnt()).isEqualTo(1);

        // when: 마지막 대댓글 삭제
        commentService.delete(post.getId(), reply2);

        // then: 부모까지 삭제
        assertThat(find(reply2)).isNull();
        assertThat(find(parentId)).isNull();
        assertThat(commentCnt()).isZero();
    }

    @Test
    @DisplayName("대댓글이 없는 최상위 댓글은 행째 지워지고 댓글 수가 1 감소한다")
    void deleteTopLevelWithoutReplies_removesRow() {
        Long id = add(author, null);
        assertThat(commentCnt()).isEqualTo(1);

        TestAuth.login(author.getId(), Role.USER);
        commentService.delete(post.getId(), id);

        assertThat(find(id)).isNull();
        assertThat(commentCnt()).isZero();
    }
}
