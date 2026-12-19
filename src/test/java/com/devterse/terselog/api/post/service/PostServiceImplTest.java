package com.devterse.terselog.api.post.service;

import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.constants.PostCode;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.constants.BoardCode;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import org.springframework.data.domain.PageRequest;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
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
    @Mock PostCreateRateLimiter postCreateRateLimiter;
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
        TestAuth.login(1L, Role.USER);

        postService.edit(100L, editRequest());

        assertThat(post.getTitle()).isEqualTo("new");
        assertThat(post.getContent()).isEqualTo("newc");
    }

    @Test
    @DisplayName("ADMIN은 타인의 게시글도 수정할 수 있다")
    void edit_admin() {
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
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

    private PostResponse detail(int viewCnt) {
        PostResponse base = PostResponse.of(post);
        return base.withViewCnt(viewCnt);
    }

    @Test
    @DisplayName("비로그인 첫 조회는 IP 기준으로 기록하고, 응답 조회수는 DB 값 + 반환된 증가분(이번 조회 포함)이다")
    void get_firstView_addsPending() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.getTitle()).isEqualTo("t");
        assertThat(response.getViewCnt()).isEqualTo(6);
        InOrder order = inOrder(postRepository, postViewRepository);
        order.verify(postRepository).findDetailById(100L);
        order.verify(postViewRepository).recordView(100L, "ip:1.2.3.4");
        verify(postRepository, never()).existsById(any());
    }

    @Test
    @DisplayName("중복 조회도 DB 값 + 아직 반영되지 않은 증가분을 응답한다")
    void get_repeatView_returnsDbPlusPending() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(3L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.getViewCnt()).isEqualTo(8);
    }

    @Test
    @DisplayName("Redis 장애(recordView가 0)면 DB 값 그대로 응답한다")
    void get_redisDown_returnsDbValue() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(0L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.getViewCnt()).isEqualTo(5);
    }

    @Test
    @DisplayName("get은 DB에 조회수를 더하지 않는다(Redis에만 쌓는다)")
    void get_doesNotWriteViewCountToDb() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        postService.get(100L, "1.2.3.4");

        verify(postRepository, never()).addViewCount(any(), anyInt());
    }

    @Test
    @DisplayName("로그인 사용자는 IP가 아니라 회원 ID 기준으로 조회 기록을 남긴다")
    void get_loginUser_usesUserId() {
        given(postViewRepository.recordView(100L, "user:7")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(PostResponse.of(post)));
        TestAuth.login(7L, Role.USER);

        postService.get(100L, "1.2.3.4");

        verify(postViewRepository).recordView(100L, "user:7");
    }

    @Test
    @DisplayName("로그인 사용자가 좋아요한 글을 조회하면 liked=true이고 DB 값 + 증가분이 응답된다")
    void get_loginUser_liked() {
        // given
        given(postViewRepository.recordView(100L, "user:7")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(2)));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(true);
        TestAuth.login(7L, Role.USER);

        // when
        var response = postService.get(100L, "1.2.3.4");

        // then
        assertThat(response.isLiked()).isTrue();
        assertThat(response.getViewCnt()).isEqualTo(3);
    }

    @Test
    @DisplayName("비로그인 조회는 좋아요 여부를 조회하지 않고 liked=false다")
    void get_anonymous_notLiked() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(0L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(PostResponse.of(post)));

        var response = postService.get(100L, "1.2.3.4");

        assertThat(response.isLiked()).isFalse();
        verify(postLikeRepository, never()).existsByPostIdAndUserId(any(), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" ", ""})
    @DisplayName("비로그인 조회에서 IP가 null·공백이면 조회 기록 키는 ip:unknown이다")
    void get_blankIp_usesUnknown(String clientIp) {
        given(postViewRepository.recordView(100L, "ip:unknown")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        var response = postService.get(100L, clientIp);

        assertThat(response.getViewCnt()).isEqualTo(6);
        verify(postViewRepository).recordView(100L, "ip:unknown");
    }

    @Test
    @DisplayName("비로그인 조회에서 IP의 앞뒤 공백은 지우고 기록 키를 만든다")
    void get_ipWithSpaces_isStripped() {
        given(postViewRepository.recordView(100L, "ip:1.2.3.4")).willReturn(1L);
        given(postRepository.findDetailById(100L)).willReturn(Optional.of(detail(5)));

        postService.get(100L, " 1.2.3.4 ");

        verify(postViewRepository).recordView(100L, "ip:1.2.3.4");
    }

    @Test
    @DisplayName("없는 게시글은 POST_NOT_FOUND이고 조회 기록(Redis)을 남기지 않는다")
    void get_notFound() {
        given(postRepository.findDetailById(999L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> postService.get(999L, "1.2.3.4"))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postViewRepository, never()).recordView(any(), any());
        verify(postRepository, never()).addViewCount(any(), anyInt());
    }

    @Test
    @DisplayName("처음 누른 좋아요는 잠근 값+1을 응답하고 저장 뒤 좋아요 수를 올린다")
    void like_first() {
        // given
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.of(4));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(false);
        given(postRepository.getReferenceById(100L)).willReturn(post);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.like(100L);

        // then
        assertThat(response.isLiked()).isTrue();
        assertThat(response.getLikeCnt()).isEqualTo(5);
        InOrder order = inOrder(postRepository, postLikeRepository);
        order.verify(postRepository).findLikeCountByIdForUpdate(100L);
        order.verify(postLikeRepository).save(any(PostLike.class));
        order.verify(postRepository).incrementLikeCount(100L);
        verify(postRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("이미 누른 좋아요는 잠근 값을 그대로 응답하고 저장·증가를 하지 않는다")
    void like_alreadyLiked_idempotent() {
        // given
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.of(3));
        given(postLikeRepository.existsByPostIdAndUserId(100L, 7L)).willReturn(true);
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
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(7L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.like(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postLikeRepository, never()).save(any());
    }

    @Test
    @DisplayName("좋아요를 취소하면 지운 행이 있을 때 좋아요 수를 내리고 잠근 값-1을 응답한다")
    void unlike_liked() {
        // given
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.of(3));
        given(postLikeRepository.deleteByPostIdAndUserId(100L, 7L)).willReturn(1);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.unlike(100L);

        // then
        assertThat(response.isLiked()).isFalse();
        assertThat(response.getLikeCnt()).isEqualTo(2);
        verify(postRepository).decrementLikeCount(100L);
    }

    @Test
    @DisplayName("잠근 값이 0이어도 취소 응답은 0 아래로 내려가지 않는다")
    void unlike_zeroBoundary() {
        // given
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.of(0));
        given(postLikeRepository.deleteByPostIdAndUserId(100L, 7L)).willReturn(1);
        TestAuth.login(7L, Role.USER);

        // when
        PostLikeResponse response = postService.unlike(100L);

        // then
        assertThat(response.getLikeCnt()).isZero();
    }

    @Test
    @DisplayName("누르지 않은 좋아요를 취소하면 좋아요 수를 바꾸지 않고 잠근 값을 응답한다")
    void unlike_notLiked_idempotent() {
        // given
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.of(2));
        given(postLikeRepository.deleteByPostIdAndUserId(100L, 7L)).willReturn(0);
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
        given(postRepository.findLikeCountByIdForUpdate(100L)).willReturn(Optional.empty());
        TestAuth.login(7L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.unlike(100L))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
        verify(postLikeRepository, never()).deleteByPostIdAndUserId(any(), any());
    }

    private Board adminBoard() {
        Board adminBoard = Board.builder().name("공지").description("d").writePermission(BoardWritePermission.ADMIN).build();
        ReflectionTestUtils.setField(adminBoard, "id", 20L);
        return adminBoard;
    }

    @Test
    @DisplayName("관리자 전용 게시판에 일반 회원이 글을 쓰면 POST_WRITE_FORBIDDEN이고 저장하지 않는다")
    void save_adminBoard_userForbidden() {
        // given
        given(boardRepository.findById(20L)).willReturn(Optional.of(adminBoard()));
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.save(20L, PostCreate.builder().title("t").content("c").build()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_WRITE_FORBIDDEN));
        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("관리자 전용 게시판에 ADMIN은 글을 쓸 수 있다")
    void save_adminBoard_admin() {
        // given
        given(boardRepository.findById(20L)).willReturn(Optional.of(adminBoard()));
        given(postRepository.save(any(Post.class))).willAnswer(inv -> {
            Post saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 200L);
            return saved;
        });
        TestAuth.login(99L, Role.ADMIN);

        // when
        Long id = postService.save(20L, PostCreate.builder().title("t").content("c").build());

        // then
        assertThat(id).isEqualTo(200L);
    }

    @Test
    @DisplayName("회원 게시판(기본값)에는 일반 회원도 글을 쓸 수 있다")
    void save_memberBoard_user() {
        // given
        given(boardRepository.findById(10L)).willReturn(Optional.of(board));
        given(postRepository.save(any(Post.class))).willAnswer(inv -> inv.getArgument(0));
        TestAuth.login(1L, Role.USER);

        // when
        postService.save(10L, PostCreate.builder().title("t").content("c").build());

        // then
        verify(postRepository).save(any(Post.class));
    }

    @Test
    @DisplayName("일반 회원이 글을 관리자 전용 게시판으로 옮기면 POST_WRITE_FORBIDDEN이고 글은 바뀌지 않는다")
    void edit_moveToAdminBoard_userForbidden() {
        // given
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(20L)).willReturn(Optional.of(adminBoard()));
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> postService.edit(100L, PostEdit.builder().title("new").content("newc").boardId(20L).build()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_WRITE_FORBIDDEN));
        assertThat(post.getTitle()).isEqualTo("t");
        assertThat(post.getBoard()).isSameAs(board);
    }

    @Test
    @DisplayName("다른 게시판으로 옮기면 그 게시판으로 바뀐다")
    void edit_moveToMemberBoard() {
        // given
        Board other = Board.builder().name("자유2").description("d").build();
        ReflectionTestUtils.setField(other, "id", 30L);
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        given(boardRepository.findById(30L)).willReturn(Optional.of(other));
        TestAuth.login(1L, Role.USER);

        // when
        postService.edit(100L, PostEdit.builder().title("new").content("newc").boardId(30L).build());

        // then
        assertThat(post.getBoard()).isSameAs(other);
    }

    @Test
    @DisplayName("같은 게시판에 남는 수정은 글쓰기 권한을 다시 보지 않는다(관리자 전용으로 바뀐 게시판의 자기 글)")
    void edit_sameAdminBoard_skipsWriteCheck() {
        // given
        Board adminBoard = adminBoard();
        ReflectionTestUtils.setField(post, "board", adminBoard);
        given(postRepository.findByIdForUpdate(100L)).willReturn(Optional.of(post));
        TestAuth.login(1L, Role.USER);

        // when
        postService.edit(100L, PostEdit.builder().title("new").content("newc").boardId(20L).build());

        // then
        assertThat(post.getTitle()).isEqualTo("new");
        verify(boardRepository, never()).findById(any());
    }

    @Test
    @DisplayName("없는 게시판의 목록은 빈 목록이 아니라 BOARD_NOT_FOUND이고 목록 쿼리를 실행하지 않는다")
    void getList_boardNotFound() {
        // given
        given(boardRepository.existsById(999L)).willReturn(false);

        // when, then
        assertThatThrownBy(() -> postService.getList(999L, PostSearch.builder().build(), PageRequest.of(0, 10)))
                .isInstanceOfSatisfying(BoardException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(BoardCode.BOARD_NOT_FOUND));
        verify(postRepository, never()).getList(any(), any(), any());
    }

    @Test
    @DisplayName("등록 횟수 한도를 넘으면 429(p013)이고 게시판 조회·저장을 하지 않는다")
    void save_rateLimited() {
        TestAuth.login(1L, Role.USER);
        org.mockito.Mockito.doThrow(PostException.createRateLimited()).when(postCreateRateLimiter).check(1L);

        assertThatThrownBy(() -> postService.save(10L, PostCreate.builder().title("t").content("c").build()))
                .isInstanceOfSatisfying(PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_CREATE_RATE_LIMITED));
        org.mockito.Mockito.verifyNoInteractions(boardRepository, postRepository);
    }
}
