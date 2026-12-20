package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostLike;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.util.Set;
import java.util.UUID;

import static com.devterse.terselog.api.post.entity.QPostLike.postLike;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostLikeRepository의 벌크 DELETE(Custom 구현)와 PostRepository 좋아요 카운터를 실제 MariaDB로 확인한다.
 * 댓글 카운터는 CommentCountQueryDbTest가 덮는다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostLikeCounterDbTest {

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired PostRepository postRepository;
    @Autowired PostLikeRepository postLikeRepository;

    Post post;
    Post otherPost;
    User user1;
    User user2;

    @BeforeEach
    void setUp() {
        user1 = newUser();
        user2 = newUser();
        Board board = Board.builder().name("b").description("d").build();
        em.persist(board);
        post = Post.builder().title("t").content("c").board(board).user(user1).build();
        otherPost = Post.builder().title("t2").content("c").board(board).user(user1).build();
        em.persist(post);
        em.persist(otherPost);
        em.flush();
    }

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().username("t" + u).email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
    }

    private int likeCnt() {
        em.clear();
        return postRepository.findById(post.getId()).orElseThrow().getLikeCnt();
    }

    private long likeRows(Post p) {
        return query.select(postLike.count()).from(postLike).where(postLike.post.id.eq(p.getId())).fetchOne();
    }

    @Test
    @DisplayName("deleteByPostIdAndUserId는 그 회원의 좋아요만 지우고 지운 행 수를 돌려준다")
    void deleteByPostIdAndUserId() {
        postLikeRepository.save(PostLike.builder().post(post).user(user1).build());
        postLikeRepository.save(PostLike.builder().post(post).user(user2).build());

        // flush되지 않은 대기 중 INSERT도 지워진다(삭제 전 flush)
        assertThat(postLikeRepository.deleteByPostIdAndUserId(post.getId(), user1.getId())).isEqualTo(1);
        assertThat(postLikeRepository.deleteByPostIdAndUserId(post.getId(), user1.getId())).isZero();
        assertThat(likeRows(post)).isEqualTo(1);
    }

    @Test
    @DisplayName("deleteAllByPostId는 그 글의 좋아요를 모두 지우고 지운 행 수를 돌려주며 다른 글은 건드리지 않는다")
    void deleteAllByPostId() {
        postLikeRepository.save(PostLike.builder().post(post).user(user1).build());
        postLikeRepository.save(PostLike.builder().post(post).user(user2).build());
        postLikeRepository.save(PostLike.builder().post(otherPost).user(user1).build());

        assertThat(postLikeRepository.deleteAllByPostId(post.getId())).isEqualTo(2);
        assertThat(likeRows(post)).isZero();
        assertThat(likeRows(otherPost)).isEqualTo(1);
    }

    @Test
    @DisplayName("incrementLikeCount는 1 증가시키고 영속성 컨텍스트의 옛 값이 남지 않는다")
    void incrementLikeCount() {
        assertThat(postRepository.incrementLikeCount(post.getId())).isEqualTo(1);
        assertThat(postRepository.incrementLikeCount(post.getId())).isEqualTo(1);

        assertThat(postRepository.findById(post.getId()).orElseThrow().getLikeCnt()).isEqualTo(2);
    }

    @Test
    @DisplayName("decrementLikeCount는 1 감소시키고 0 미만으로 내려가지 않는다")
    void decrementLikeCountFloor() {
        postRepository.incrementLikeCount(post.getId());

        postRepository.decrementLikeCount(post.getId());
        assertThat(likeCnt()).isZero();
        postRepository.decrementLikeCount(post.getId());
        assertThat(likeCnt()).isZero();
    }

    @Test
    @DisplayName("deleteByPostIdAndUserId 전에 대기 중인 변경(em.remove)이 먼저 flush된다")
    void pendingChangeIsFlushedBeforeBulkDelete() {
        PostLike like = postLikeRepository.save(PostLike.builder().post(post).user(user1).build());
        em.remove(like);   // 아직 DELETE가 나가지 않은 상태

        // flush 없이 벌크 DELETE만 나가면 지운 행 수가 1이 된다. flush가 먼저면 이미 지워져 0이다
        assertThat(postLikeRepository.deleteByPostIdAndUserId(post.getId(), user1.getId())).isZero();
        assertThat(likeRows(post)).isZero();
    }

    @Test
    @DisplayName("카운터 갱신 전에 대기 중인 삭제가 먼저 flush된다")
    void pendingDeleteIsFlushedBeforeCounterUpdate() {
        PostLike like = postLikeRepository.save(PostLike.builder().post(post).user(user1).build());
        em.flush();
        em.remove(like);

        postRepository.incrementLikeCount(post.getId());   // 내부 flush로 DELETE 반영

        assertThat(likeRows(post)).isZero();
    }
}
