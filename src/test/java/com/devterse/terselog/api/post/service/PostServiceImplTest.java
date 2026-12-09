package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.auth.security.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.constant.PostCode;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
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
    @Mock CommentRepository commentRepository;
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
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        TestAuth.login(1L, Role.USER);

        postService.edit(100L, editRequest());

        assertThat(post.getTitle()).isEqualTo("new");
        assertThat(post.getContent()).isEqualTo("newc");
    }

    @Test
    @DisplayName("ADMIN은 타인의 게시글도 수정할 수 있다")
    void edit_admin() {
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        TestAuth.login(99L, Role.ADMIN);

        postService.edit(100L, editRequest());

        assertThat(post.getTitle()).isEqualTo("new");
    }

    @Test
    @DisplayName("타인이 수정하면 POST_UPDATE_FORBIDDEN")
    void edit_forbidden() {
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> postService.edit(100L, editRequest()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_UPDATE_FORBIDDEN));
        assertThat(post.getTitle()).isEqualTo("t");
    }

    @Test
    @DisplayName("없는 글을 수정하면 POST_NOT_FOUND")
    void edit_notFound() {
        given(postRepository.findPostById(100L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> postService.edit(100L, editRequest()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }

    @Test
    @DisplayName("작성자는 게시글을 삭제할 수 있다")
    void delete_author() {
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        TestAuth.login(1L, Role.USER);

        postService.delete(100L);

        InOrder order = inOrder(commentRepository, postRepository);
        order.verify(commentRepository).deleteRepliesByPostId(100L);
        order.verify(commentRepository).deleteAllByPostId(100L);
        order.verify(postRepository).delete(post);
    }

    @Test
    @DisplayName("ADMIN은 타인의 게시글도 삭제할 수 있다")
    void delete_admin() {
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        TestAuth.login(99L, Role.ADMIN);

        postService.delete(100L);

        InOrder order = inOrder(commentRepository, postRepository);
        order.verify(commentRepository).deleteRepliesByPostId(100L);
        order.verify(commentRepository).deleteAllByPostId(100L);
        order.verify(postRepository).delete(post);
    }

    @Test
    @DisplayName("타인이 삭제하면 POST_DELETE_FORBIDDEN이고 삭제되지 않는다")
    void delete_forbidden() {
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> postService.delete(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_DELETE_FORBIDDEN));
        verify(postRepository, never()).delete(any());
        verify(commentRepository, never()).deleteRepliesByPostId(any());
        verify(commentRepository, never()).deleteAllByPostId(any());
    }

    @Test
    @DisplayName("없는 글을 삭제하면 POST_NOT_FOUND")
    void delete_notFound() {
        given(postRepository.findPostById(100L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> postService.delete(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }

    @Test
    @DisplayName("게시글 조회 시 조회수를 먼저 증가시킨 뒤 게시글을 조회해 반환한다")
    void get_incrementsViewCountThenFetches() {
        given(postRepository.incrementViewCount(100L)).willReturn(1);
        given(postRepository.findPostById(100L)).willReturn(Optional.of(post));

        var response = postService.get(100L);

        assertThat(response.getTitle()).isEqualTo("t");
        InOrder order = inOrder(postRepository);
        order.verify(postRepository).incrementViewCount(100L);
        order.verify(postRepository).findPostById(100L);
    }

    @Test
    @DisplayName("없는 게시글 조회 시 POST_NOT_FOUND이고 게시글 조회는 호출되지 않는다")
    void get_notFound() {
        given(postRepository.incrementViewCount(999L)).willReturn(0);

        assertThatThrownBy(() -> postService.get(999L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postRepository, never()).findPostById(any());
    }
}
