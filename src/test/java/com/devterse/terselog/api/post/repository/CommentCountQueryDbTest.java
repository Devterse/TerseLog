package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 테스트 전용 MariaDB(TestContainers)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class CommentCountQueryDbTest {

    @Autowired EntityManager em;
    @Autowired PostRepository postRepository;
    @Autowired CommentRepository commentRepository;

    Post post;
    User user;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        Board board = Board.builder().name("b").description("d").build();
        em.persist(board);
        post = Post.builder().title("t").content("c").board(board).user(user).build();
        em.persist(post);
        em.flush();
    }

    private int cnt() {
        em.clear();
        return postRepository.findById(post.getId()).orElseThrow().getCommentCnt();
    }

    private Comment saveComment(Comment parent) {
        return commentRepository.save(Comment.builder().post(post).parent(parent).content("내용").user(user).build());
    }

    @Test
    @DisplayName("incrementCommentCount는 commentCnt를 1 증가시킨다")
    void increment() {
        assertThat(postRepository.incrementCommentCount(post.getId())).isEqualTo(1);
        assertThat(postRepository.incrementCommentCount(post.getId())).isEqualTo(1);
        assertThat(cnt()).isEqualTo(2);
    }

    @Test
    @DisplayName("decrementCommentCount는 commentCnt를 1 감소시킨다")
    void decrement() {
        postRepository.incrementCommentCount(post.getId());
        postRepository.incrementCommentCount(post.getId());
        postRepository.incrementCommentCount(post.getId());

        assertThat(postRepository.decrementCommentCount(post.getId())).isEqualTo(1);

        assertThat(cnt()).isEqualTo(2);
    }

    @Test
    @DisplayName("decrementCommentCount는 0 미만으로 내려가지 않는다")
    void decrement_notBelowZero() {
        postRepository.incrementCommentCount(post.getId());

        postRepository.decrementCommentCount(post.getId());
        assertThat(cnt()).isZero();

        postRepository.decrementCommentCount(post.getId());
        assertThat(cnt()).isZero();
    }

    @Test
    @DisplayName("대댓글 -> 부모 댓글 -> 게시글 순 벌크 삭제는 FK 위반 없이 모두 지운다")
    void bulkDelete_order() {
        Comment parent = saveComment(null);
        Comment reply1 = saveComment(parent);
        Comment reply2 = saveComment(parent);
        Comment other = saveComment(null);
        em.flush();
        em.clear();

        commentRepository.deleteRepliesByPostId(post.getId());
        assertThat(commentRepository.findAll()).extracting(Comment::getId)
                .contains(parent.getId(), other.getId())
                .doesNotContain(reply1.getId(), reply2.getId());
        em.clear();

        commentRepository.deleteAllByPostId(post.getId());
        postRepository.delete(postRepository.findById(post.getId()).orElseThrow());
        em.flush();
        em.clear();

        assertThat(commentRepository.findAllById(List.of(parent.getId(), other.getId()))).isEmpty();
        assertThat(postRepository.findById(post.getId())).isEmpty();
    }
}
