package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.comment.service.CommentPostDeletionListener;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostLike;
import com.devterse.terselog.api.post.repository.PostViewRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 좋아요(유니크 제약, 원자 UPDATE)와 내 글 목록을 실제 JPA로 확인한다.
 * 로컬 MariaDB(test DB)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, PostServiceImpl.class, CommentPostDeletionListener.class})
class PostLikeDbTest {

    @Autowired EntityManager em;
    @Autowired PostService postService;
    @MockitoBean PostViewRepository postViewRepository;   // Redis 없이 실행

    Board board;
    User author;
    User other;
    Post post;

    @BeforeEach
    void setUp() {
        author = newUser();
        other = newUser();
        board = Board.builder().name("b").description("d").build();
        em.persist(board);
        post = newPost(author, "t");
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

    private Post newPost(User writer, String title) {
        Post p = Post.builder().title(title).content("c").board(board).user(writer).build();
        em.persist(p);
        return p;
    }

    private int likeCnt() {
        em.clear();
        return em.find(Post.class, post.getId()).getLikeCnt();
    }

    private long likeRows() {
        return em.createQuery("select count(l) from PostLike l where l.post.id = :id", Long.class)
                .setParameter("id", post.getId()).getSingleResult();
    }

    @Test
    @DisplayName("좋아요를 두 번 눌러도 한 번만 저장되고 좋아요 수는 1이다")
    void like_twice_countsOnce() {
        // given
        TestAuth.login(other.getId(), Role.USER);

        // when
        postService.like(post.getId());
        PostLikeResponse response = postService.like(post.getId());

        // then
        assertThat(response.isLiked()).isTrue();
        assertThat(response.getLikeCnt()).isEqualTo(1);
        assertThat(likeCnt()).isEqualTo(1);
        assertThat(likeRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("여러 회원의 좋아요가 각각 반영되고, 취소하면 그 회원 것만 빠진다")
    void like_unlike_multipleUsers() {
        // given
        TestAuth.login(author.getId(), Role.USER);
        postService.like(post.getId());
        TestAuth.login(other.getId(), Role.USER);
        postService.like(post.getId());

        // when
        PostLikeResponse response = postService.unlike(post.getId());
        PostLikeResponse again = postService.unlike(post.getId());

        // then
        assertThat(response.isLiked()).isFalse();
        assertThat(response.getLikeCnt()).isEqualTo(1);
        assertThat(again.getLikeCnt()).isEqualTo(1);
        assertThat(likeCnt()).isEqualTo(1);
        assertThat(likeRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("좋아요한 회원이 게시글을 조회하면 liked=true, 다른 회원은 false다")
    void get_likedFlag() {
        // given
        TestAuth.login(other.getId(), Role.USER);
        postService.like(post.getId());

        // when
        boolean likedByOther = postService.get(post.getId(), "1.1.1.1").isLiked();
        TestAuth.login(author.getId(), Role.USER);
        boolean likedByAuthor = postService.get(post.getId(), "1.1.1.1").isLiked();

        // then
        assertThat(likedByOther).isTrue();
        assertThat(likedByAuthor).isFalse();
    }

    @Test
    @DisplayName("좋아요와 댓글·대댓글이 있는 게시글도 FK 오류 없이 삭제되고, 댓글은 comment의 삭제 리스너가 함께 지운다")
    void delete_postWithLikesAndComments() {
        // given
        TestAuth.login(other.getId(), Role.USER);
        postService.like(post.getId());
        Comment parent = Comment.builder().post(em.find(Post.class, post.getId())).content("댓글입니다 열글자이상").user(em.find(User.class, other.getId())).build();
        em.persist(parent);
        em.persist(Comment.builder().post(em.find(Post.class, post.getId())).parent(parent).content("대댓글입니다 열글자이상").user(em.find(User.class, other.getId())).build());
        em.flush();
        em.clear();   // 운영처럼 댓글이 영속성 컨텍스트에 없는 상태에서 삭제한다(Hibernate 7은 flush 때 삭제된 게시글을 참조하는 관리 중 댓글을 거부한다)

        // when
        TestAuth.login(author.getId(), Role.USER);
        postService.delete(post.getId());
        em.flush();
        em.clear();

        // then
        assertThat(em.find(Post.class, post.getId())).isNull();
        assertThat(likeRows()).isZero();
        assertThat(em.createQuery("select count(c) from Comment c where c.post.id = :id", Long.class)
                .setParameter("id", post.getId()).getSingleResult()).isZero();
    }

    @Test
    @DisplayName("내 글 목록은 내가 쓴 글만 최신순으로 준다")
    void getMyPosts_onlyMine_newestFirst() {
        // given
        newPost(author, "second");
        newPost(other, "others");
        em.flush();
        TestAuth.login(author.getId(), Role.USER);

        // when
        Page<PostSummaryResponse> page = postService.getMyPosts(PageRequest.of(0, 10));

        // then
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(PostSummaryResponse::getTitle).containsExactly("second", "t");
        assertThat(page.getContent()).allSatisfy(p -> assertThat(p.getUser().getId()).isEqualTo(author.getId()));
    }

    @Test
    @DisplayName("PostLike는 (post_id, user_id) 유니크 제약을 가진다")
    void uniqueConstraint() {
        // given
        em.persist(PostLike.builder().post(post).user(other).build());
        em.flush();

        // when, then
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
            em.persist(PostLike.builder().post(post).user(other).build());
            em.flush();
        }).isInstanceOf(org.hibernate.exception.ConstraintViolationException.class);
    }
}
