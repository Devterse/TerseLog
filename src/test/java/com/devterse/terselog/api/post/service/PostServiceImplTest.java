package com.devterse.terselog.api.post.service;

import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.constants.PostCode;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.entity.PostLike;
import com.devterse.terselog.api.post.repository.PostLikeRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import com.devterse.terselog.api.post.event.PostDeletingEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PostServiceImplTest {

    @Mock PostRepository postRepository;
    @Mock BoardRepository boardRepository;
    @Mock UserRepository userRepository;
    @Mock PostViewRepository postViewRepository;
    @Mock PostLikeRepository postLikeRepository;
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks PostServiceImpl postService;

    Post post;
    Board board;

    @BeforeEach
    void setUp() {
        User author = User.builder().username("a").email("a@a.com").password("pw").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(author, "id", 1L);
        board = Board.builder().name("b").description("d").build();
        ReflectionTestUtils.setField(board, "id", 10L);
        post = Post.builder().title("t").content("c").board(board).user(author).build();
        ReflectionTestUtils.setField(post, "id", 100L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private PostEdit editRequest() {
        return PostEdit.builder().title("new").content("newc").boardId(10L).build();
    }

    @Test
    @DisplayName("작성자는 게시글을 수정할 수 있다")
    void edit_author() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        TestAuth.login(1L, Role.USER);

        postService.edit(100L, editRequest());

        assertThat(post.getTitle()).isEqualTo("new");
        assertThat(post.getContent()).isEqualTo("newc");
    }

    @Test
    @DisplayName("ADMIN은 타인의 게시글도 수정할 수 있다")
    void edit_admin() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        TestAuth.login(99L, Role.ADMIN);

        postService.edit(100L, editRequest());

        assertThat(post.getTitle()).isEqualTo("new");
    }

    @Test
    @DisplayName("타인이 수정하면 POST_UPDATE_FORBIDDEN")
    void edit_forbidden() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> postService.edit(100L, editRequest()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_UPDATE_FORBIDDEN));
        assertThat(post.getTitle()).isEqualTo("t");
    }

    @Test
    @DisplayName("없는 글을 수정하면 POST_NOT_FOUND")
    void edit_notFound() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> postService.edit(100L, editRequest()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }

    @Test
    @DisplayName("작성자는 게시글을 삭제할 수 있다")
    void delete_author() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        TestAuth.login(1L, Role.USER);

        postService.delete(100L);

        // 게시글 행 락 → 댓글 정리 이벤트(comment가 같은 트랜잭션에서 삭제) → 좋아요 → 게시글 순서
        InOrder order = inOrder(postRepository, eventPublisher, postLikeRepository);
        order.verify(postRepository).findByIdForUpdate(100L);
        order.verify(eventPublisher).publishEvent(new PostDeletingEvent(100L));
        order.verify(postLikeRepository).deleteAllByPostId(100L);
        order.verify(postRepository).delete(post);
    }

    @Test
    @DisplayName("ADMIN은 타인의 게시글도 삭제할 수 있다")
    void delete_admin() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        TestAuth.login(99L, Role.ADMIN);

        postService.delete(100L);

        // 게시글 행 락 → 댓글 정리 이벤트(comment가 같은 트랜잭션에서 삭제) → 좋아요 → 게시글 순서
        InOrder order = inOrder(postRepository, eventPublisher, postLikeRepository);
        order.verify(postRepository).findByIdForUpdate(100L);
        order.verify(eventPublisher).publishEvent(new PostDeletingEvent(100L));
        order.verify(postLikeRepository).deleteAllByPostId(100L);
        order.verify(postRepository).delete(post);
    }

    @Test
    @DisplayName("타인이 삭제하면 POST_DELETE_FORBIDDEN이고 삭제되지 않는다")
    void delete_forbidden() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> postService.delete(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_DELETE_FORBIDDEN));
        verify(postRepository, never()).delete(any());
        verify(eventPublisher, never()).publishEvent(any());
        verify(postLikeRepository, never()).deleteAllByPostId(any());
    }

    @Test
    @DisplayName("없는 글을 삭제하면 POST_NOT_FOUND")
    void delete_notFound() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> postService.delete(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }

    @Test
    @DisplayName("비로그인 첫 조회는 IP 기준으로 기록하고 조회수를 먼저 증가시킨 뒤 게시글을 조회해 반환한다")
    void get_firstView_incrementsViewCountThenFetches() {
        given(postRepository.existsById(100L)).willReturn(true);
        given(postViewRepository.markViewed(100L, "ip:1.2.3.4")).willReturn(true);
        given(postRepository.incrementViewCount(100L)).willReturn(1);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.getTitle()).isEqualTo("t");
        InOrder order = inOrder(postRepository);
        order.verify(postRepository).incrementViewCount(100L);
        order.verify(postRepository).findPostById(100L);
    }

    @Test
    @DisplayName("로그인 사용자는 IP가 아니라 회원 ID 기준으로 조회 기록을 남긴다")
    void get_loginUser_usesUserId() {
        given(postRepository.existsById(100L)).willReturn(true);
        given(postViewRepository.markViewed(100L, "user:7")).willReturn(true);
        given(postRepository.incrementViewCount(100L)).willReturn(1);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        TestAuth.login(7L, Role.USER);

        postService.get(100L, "1.2.3.4");

        verify(postViewRepository).markViewed(100L, "user:7");
        verify(postRepository).incrementViewCount(100L);
    }

    @Test
    @DisplayName("로그인 사용자가 좋아요한 글을 조회하면 liked=true다")
    void get_loginUser_liked() {
        given(postRepository.existsById(100L)).willReturn(true);
        // given
        given(postViewRepository.markViewed(100L, "user:7")).willReturn(false);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(true);
        TestAuth.login(7L, Role.USER);

        // when
        var response = postService.get(100L, "1.2.3.4");

        // then
        assertThat(response.isLiked()).isTrue();
    }

    @Test
    @DisplayName("비로그인 조회는 좋아요 여부를 조회하지 않고 liked=false다")
    void get_anonymous_notLiked() {
        given(postRepository.existsById(100L)).willReturn(true);
        // given
        given(postViewRepository.markViewed(100L, "ip:1.2.3.4")).willReturn(false);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));

        // when
        var response = postService.get(100L, "1.2.3.4");

        // then
        assertThat(response.isLiked()).isFalse();
        verify(postLikeRepository, never()).existsByPostIdAndUserId(any(), any());
    }

    @Test
    @DisplayName("처음 누른 좋아요는 저장하고 좋아요 수를 원자적으로 올린다")
    void like_first() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(false);
        given(postRepository.findLikeCountById(100L)).willReturn(1);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.like(100L);

        // then
        assertThat(response.isLiked()).isTrue();
        assertThat(response.getLikeCnt()).isEqualTo(1);
        InOrder order = inOrder(postLikeRepository, postRepository);
        order.verify(postLikeRepository).save(any(PostLike.class));
        order.verify(postRepository).incrementLikeCount(100L);
    }

    @Test
    @DisplayName("이미 누른 좋아요는 다시 저장하지 않고 좋아요 수도 그대로다")
    void like_alreadyLiked_idempotent() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(true);
        given(postRepository.findLikeCountById(100L)).willReturn(3);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.like(100L);

        // then
        assertThat(response.isLiked()).isTrue();
        assertThat(response.getLikeCnt()).isEqualTo(3);
        verify(postLikeRepository, never()).save(any());
        verify(postRepository, never()).incrementLikeCount(any());
    }

    @Test
    @DisplayName("없는 글에 좋아요하면 POST_NOT_FOUND")
    void like_notFound() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(7L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.like(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postLikeRepository, never()).save(any());
    }

    @Test
    @DisplayName("좋아요를 취소하면 지운 행이 있을 때만 좋아요 수를 내린다")
    void unlike_liked() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(postLikeRepository.deleteByPostIdAndUserId(100L, 7L)).willReturn(1);
        given(postRepository.findLikeCountById(100L)).willReturn(0);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.unlike(100L);

        // then
        assertThat(response.isLiked()).isFalse();
        verify(postRepository).decrementLikeCount(100L);
    }

    @Test
    @DisplayName("누르지 않은 좋아요를 취소하면 좋아요 수를 바꾸지 않는다")
    void unlike_notLiked_idempotent() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(postLikeRepository.deleteByPostIdAndUserId(100L, 7L)).willReturn(0);
        given(postRepository.findLikeCountById(100L)).willReturn(2);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.unlike(100L);

        // then
        assertThat(response.getLikeCnt()).isEqualTo(2);
        verify(postRepository, never()).decrementLikeCount(any());
    }

    @Test
    @DisplayName("없는 글의 좋아요를 취소하면 POST_NOT_FOUND")
    void unlike_notFound() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(7L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.unlike(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postLikeRepository, never()).deleteByPostIdAndUserId(any(), any());
    }

    @Test
    @DisplayName("같은 조회자의 재조회는 조회수를 올리지 않고 게시글만 반환한다")
    void get_repeatView_doesNotIncrement() {
        given(postRepository.existsById(100L)).willReturn(true);
        given(postViewRepository.markViewed(100L, "ip:1.2.3.4")).willReturn(false);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.getTitle()).isEqualTo("t");
        verify(postRepository, never()).incrementViewCount(any());
    }

    @Test
    @DisplayName("없는 게시글은 POST_NOT_FOUND이고 조회 기록·조회수 증가·게시글 조회를 하지 않는다")
    void get_notFound() {
        given(postRepository.existsById(999L)).willReturn(false);

        assertThatThrownBy(() -> postService.get(999L, "1.2.3.4"))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postViewRepository, never()).markViewed(any(), any());
        verify(postRepository, never()).incrementViewCount(any());
        verify(postRepository, never()).findPostById(any());
    }

    @Test
    @DisplayName("존재 확인 후 조회수 증가 중 글이 삭제되면(0건 갱신) POST_NOT_FOUND")
    void get_deletedDuringIncrement() {
        given(postRepository.existsById(999L)).willReturn(true);
        given(postViewRepository.markViewed(999L, "ip:1.2.3.4")).willReturn(true);
        given(postRepository.incrementViewCount(999L)).willReturn(0);

        assertThatThrownBy(() -> postService.get(999L, "1.2.3.4"))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postRepository, never()).findPostById(any());
    }

    @Test
    @DisplayName("없는 게시글 재조회도 POST_NOT_FOUND다")
    void get_notFound_repeatView() {
        given(postRepository.existsById(999L)).willReturn(true);
        given(postViewRepository.markViewed(999L, "ip:1.2.3.4")).willReturn(false);
        given(postRepository.findPostById(999L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> postService.get(999L, "1.2.3.4"))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }
}
