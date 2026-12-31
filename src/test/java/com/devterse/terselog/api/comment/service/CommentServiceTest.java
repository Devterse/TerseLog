package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.constants.CommentCode;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.exception.CommentException;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CommentServiceTest {

    @Mock PostRepository postRepository;
    @Mock CommentRepository commentRepository;
    @Mock UserRepository userRepository;
    @Mock CommentCreateRateLimiter commentCreateRateLimiter;
    @Spy TransactionOperations transaction = TransactionOperations.withoutTransaction();
    @InjectMocks CommentService commentService;

    Post post;
    Comment comment;

    @BeforeEach
    void setUp() {
        User author = User.builder().email("a@a.com").password("pw").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(author, "id", 1L);
        Board board = Board.builder().name("b").description("d").build();
        post = Post.builder().title("t").content("c").board(board).user(author).build();
        ReflectionTestUtils.setField(post, "id", 100L);
        comment = newComment(null, 1000L, author);
        ReflectionTestUtils.setField(comment, "id", 1000L);
        // 등록·삭제는 게시글 행 락을 먼저 잡는다. 수정·조회 테스트에서는 쓰지 않으므로 lenient
        lenient().when(postRepository.lockVisibleById(eq(100L), any())).thenReturn(Optional.of(100L));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Comment newComment(Comment parent, Long id, User user) {
        Comment c = Comment.builder().post(post).parent(parent).content("내용입니다 열글자 이상").user(user).build();
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private void stubFind() {
        given(commentRepository.findById(1000L)).willReturn(Optional.of(comment));
    }

    private void stubAdd() {
        User u = comment.getUser();
        given(userRepository.getReferenceById(1L)).willReturn(u);
        given(postRepository.lockVisibleById(eq(100L), any())).willReturn(Optional.of(100L));
        given(postRepository.getReferenceById(100L)).willReturn(post);
        given(commentRepository.save(any(Comment.class))).willAnswer(i -> i.getArgument(0));
        TestAuth.login(1L, Role.USER);
    }

    private Comment saved() {
        org.mockito.ArgumentCaptor<Comment> cap = org.mockito.ArgumentCaptor.forClass(Comment.class);
        verify(commentRepository).save(cap.capture());
        return cap.getValue();
    }

    @Test
    @DisplayName("일반 댓글은 부모 없이 저장되고 댓글 수 증가 쿼리가 호출된다")
    void addComment_normal() {
        stubAdd();

        commentService.addComment(100L, CommentCreate.builder().content("내용입니다 열글자 이상").build());

        Comment c = saved();
        assertThat(c.getParent()).isNull();
        assertThat(c.getContent()).isEqualTo("내용입니다 열글자 이상");
        assertThat(c.getUser().getId()).isEqualTo(1L);
        verify(postRepository).incrementCommentCount(100L);
    }

    @Test
    @DisplayName("대댓글은 부모 댓글에 연결되고 댓글 수 증가 쿼리가 호출된다")
    void addComment_reply() {
        stubAdd();
        stubFind();

        commentService.addComment(100L, CommentCreate.builder().content("대댓글 내용입니다 열글자").parentId(1000L).build());

        assertThat(saved().getParent()).isSameAs(comment);
        verify(postRepository).incrementCommentCount(100L);
    }

    @Test
    @DisplayName("대댓글의 대댓글은 최상위 댓글에 연결된다")
    void addComment_replyToReply() {
        stubAdd();
        Comment reply = newComment(comment, 1001L, comment.getUser());
        given(commentRepository.findById(1001L)).willReturn(Optional.of(reply));

        commentService.addComment(100L, CommentCreate.builder().content("대대댓글 내용입니다 열글자").parentId(1001L).build());

        assertThat(saved().getParent()).isSameAs(comment);
        verify(postRepository).incrementCommentCount(100L);
    }

    @Test
    @DisplayName("삭제 표시된 부모의 대댓글에 답글을 달면 COMMENT_NOT_FOUND이고 저장·카운트 증가가 없다")
    void addComment_replyToReplyOfDeletedParent() {
        given(userRepository.getReferenceById(1L)).willReturn(comment.getUser());
        TestAuth.login(1L, Role.USER);
        comment.softDelete();
        Comment reply = newComment(comment, 1001L, comment.getUser());
        given(commentRepository.findById(1001L)).willReturn(Optional.of(reply));

        assertThatThrownBy(() -> commentService.addComment(100L,
                CommentCreate.builder().content("대대댓글 내용입니다 열글자").parentId(1001L).build()))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));

        verify(commentRepository, never()).save(any());
        verify(postRepository, never()).incrementCommentCount(any());
    }

    @Test
    @DisplayName("댓글 수정은 게시글 행 락을 먼저 잡은 뒤 댓글을 조회한다")
    void edit_locksPostFirst() {
        stubFind();
        TestAuth.login(1L, Role.USER);

        commentService.edit(100L, 1000L, CommentEdit.builder().content("수정된 댓글 내용입니다").build());

        org.mockito.InOrder order = inOrder(postRepository, commentRepository);
        order.verify(postRepository).lockVisibleById(eq(100L), any());
        order.verify(commentRepository).findById(1000L);
    }

    @Test
    @DisplayName("부모 댓글이 없으면 COMMENT_NOT_FOUND이고 저장되지 않는다")
    void addComment_parentNotFound() {
        User u = comment.getUser();
        given(userRepository.getReferenceById(1L)).willReturn(u);
        given(postRepository.lockVisibleById(eq(100L), any())).willReturn(Optional.of(100L));
        given(postRepository.getReferenceById(100L)).willReturn(post);
        given(commentRepository.findById(7777L)).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> commentService.addComment(100L,
                CommentCreate.builder().content("대댓글 내용입니다 열글자").parentId(7777L).build()))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        verify(commentRepository, never()).save(any());
        verify(postRepository, never()).incrementCommentCount(any());
    }

    @Test
    @DisplayName("댓글 등록은 게시글 행 락을 먼저 잡은 뒤 저장하고 댓글 수를 올린다(데드락 방지 락 순서)")
    void addComment_locksPostFirst() {
        // given
        stubAdd();

        // when
        commentService.addComment(100L, CommentCreate.builder().content("내용입니다 열글자 이상").build());

        // then
        org.mockito.InOrder order = inOrder(postRepository, commentRepository);
        order.verify(postRepository).lockVisibleById(eq(100L), any());
        order.verify(commentRepository).save(any(Comment.class));
        order.verify(postRepository).incrementCommentCount(100L);
    }

    @Test
    @DisplayName("없는 게시글에 댓글을 달면 POST_NOT_FOUND이고 저장되지 않는다")
    void addComment_postNotFound() {
        // given
        given(postRepository.lockVisibleById(eq(100L), any())).willReturn(Optional.empty());
        TestAuth.login(1L, Role.USER);

        // when, then
        assertThatThrownBy(() -> commentService.addComment(100L, CommentCreate.builder().content("내용입니다 열글자 이상").build()))
                .isInstanceOfSatisfying(com.devterse.terselog.api.post.exception.PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(com.devterse.terselog.api.post.constants.PostCode.POST_NOT_FOUND));
        verify(commentRepository, never()).save(any());
    }

    @Test
    @DisplayName("댓글 삭제는 게시글 행 락을 먼저 잡은 뒤 댓글을 조회한다(데드락 방지 락 순서)")
    void delete_locksPostFirst() {
        // given
        stubFind();
        TestAuth.login(1L, Role.USER);

        // when
        commentService.delete(100L, 1000L);

        // then
        org.mockito.InOrder order = inOrder(postRepository, commentRepository);
        order.verify(postRepository).lockVisibleById(eq(100L), any());
        order.verify(commentRepository).findById(1000L);
        order.verify(postRepository).decrementCommentCount(100L);
    }

    @Test
    @DisplayName("작성자는 댓글을 수정할 수 있다")
    void edit_author() {
        stubFind();
        TestAuth.login(1L, Role.USER);

        commentService.edit(100L, 1000L, CommentEdit.builder().content("수정된 댓글 내용입니다").build());

        assertThat(comment.getContent()).isEqualTo("수정된 댓글 내용입니다");
    }

    @Test
    @DisplayName("ADMIN은 타인 댓글도 수정할 수 있다")
    void edit_admin() {
        stubFind();
        TestAuth.login(99L, Role.ADMIN);

        commentService.edit(100L, 1000L, CommentEdit.builder().content("관리자가 수정한 내용").build());

        assertThat(comment.getContent()).isEqualTo("관리자가 수정한 내용");
    }

    @Test
    @DisplayName("타인이 수정하면 COMMENT_UPDATE_FORBIDDEN")
    void edit_forbidden() {
        stubFind();
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> commentService.edit(100L, 1000L, CommentEdit.builder().content("수정 시도 내용입니다").build()))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_UPDATE_FORBIDDEN));
        assertThat(comment.getContent()).isEqualTo("내용입니다 열글자 이상");
    }

    @Test
    @DisplayName("작성자가 삭제하면 댓글 수가 1 감소하도록 호출된다")
    void delete_author() {
        stubFind();
        TestAuth.login(1L, Role.USER);

        commentService.delete(100L, 1000L);

        verify(commentRepository).delete(comment);
        verify(postRepository).decrementCommentCount(100L);
    }

    @Test
    @DisplayName("ADMIN이 대댓글 2개가 달린 댓글을 삭제하면 삭제 표시만 하고 대댓글은 남기며 댓글 수는 1 감소한다")
    void delete_adminWithReplies() {
        stubFind();
        given(commentRepository.existsByParentId(1000L)).willReturn(true);
        TestAuth.login(99L, Role.ADMIN);

        commentService.delete(100L, 1000L);

        assertThat(comment.isDeleted()).isTrue();
        assertThat(comment.getContent()).isEmpty();
        verify(commentRepository, never()).delete(any());
        verify(postRepository).decrementCommentCount(100L);
    }

    @Test
    @DisplayName("대댓글을 삭제하면 대댓글만 직접 지우고 부모는 남는다")
    void delete_reply() {
        Comment reply = newComment(comment, 1001L, comment.getUser());
        given(commentRepository.findById(1001L)).willReturn(Optional.of(reply));
        TestAuth.login(1L, Role.USER);

        commentService.delete(100L, 1001L);

        verify(commentRepository).delete(reply);
        verify(commentRepository, never()).delete(comment);
        verify(postRepository).decrementCommentCount(100L);
    }

    @Test
    @DisplayName("삭제 표시된 부모에 다른 대댓글이 남아 있으면 부모는 지우지 않는다")
    void delete_replyOfDeletedParent_otherRepliesRemain() {
        Comment reply = newComment(comment, 1001L, comment.getUser());
        comment.softDelete();
        given(commentRepository.findById(1001L)).willReturn(Optional.of(reply));
        given(commentRepository.existsByParentId(1000L)).willReturn(true);
        TestAuth.login(1L, Role.USER);

        commentService.delete(100L, 1001L);

        verify(commentRepository).delete(reply);
        verify(commentRepository, never()).delete(comment);
    }

    @Test
    @DisplayName("삭제 표시된 부모의 마지막 대댓글을 삭제하면 부모도 지운다")
    void delete_lastReplyOfDeletedParent() {
        Comment reply = newComment(comment, 1001L, comment.getUser());
        comment.softDelete();
        given(commentRepository.findById(1001L)).willReturn(Optional.of(reply));
        TestAuth.login(1L, Role.USER);

        commentService.delete(100L, 1001L);

        verify(commentRepository).delete(reply);
        verify(commentRepository).delete(comment);
        verify(postRepository).decrementCommentCount(100L);
    }

    @Test
    @DisplayName("삭제 표시된 댓글은 다시 삭제하거나 수정할 수 없다(COMMENT_NOT_FOUND)")
    void deletedComment_notFound() {
        comment.softDelete();
        given(commentRepository.findById(1000L)).willReturn(Optional.of(comment));
        TestAuth.login(1L, Role.USER);

        assertThatThrownBy(() -> commentService.delete(100L, 1000L))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        assertThatThrownBy(() -> commentService.edit(100L, 1000L, CommentEdit.builder().content("수정 시도 내용입니다").build()))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        verify(postRepository, never()).decrementCommentCount(any());
    }

    private User newOtherUser() {
        User other = User.builder().email("o@o.com").password("pw").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(other, "id", 3L);
        return other;
    }

    @Test
    @DisplayName("타인이 삭제하면 COMMENT_DELETE_FORBIDDEN이고 삭제되지 않는다")
    void delete_forbidden() {
        stubFind();
        TestAuth.login(2L, Role.USER);

        assertThatThrownBy(() -> commentService.delete(100L, 1000L))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_DELETE_FORBIDDEN));
        verify(commentRepository, never()).delete(any());
        verify(postRepository, never()).decrementCommentCount(any());
    }

    @Test
    @DisplayName("없는 게시글의 댓글 목록은 POST_NOT_FOUND이고 목록 쿼리를 호출하지 않는다")
    void getParentComments_postNotFound() {
        // given
        Pageable pageable = PageRequest.of(0, 10);
        given(postRepository.existsVisibleById(eq(999L), any())).willReturn(false);

        // when & then
        assertThatThrownBy(() -> commentService.getParentComments(999L, pageable))
                .isInstanceOfSatisfying(com.devterse.terselog.api.post.exception.PostException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(com.devterse.terselog.api.post.constants.PostCode.POST_NOT_FOUND));
        verify(commentRepository, never()).findParentComments(any(), any());
        verify(commentRepository, never()).countRepliesByParentIds(any());
    }

    @Test
    @DisplayName("해당 게시글의 댓글이면 대댓글 페이지를 반환한다")
    void getReplies_success() {
        // given
        Pageable pageable = PageRequest.of(0, 10);
        User other = User.builder().email("o@o.com").password("pw").roles(Set.of(Role.USER)).build();
        ReflectionTestUtils.setField(other, "id", 3L);
        Comment reply = newComment(comment, 1001L, other);
        given(commentRepository.existsByIdAndPostId(1000L, 100L)).willReturn(true);
        given(postRepository.existsVisibleById(eq(100L), any())).willReturn(true);
        given(commentRepository.findRepliesByParentId(1000L, pageable))
                .willReturn(new PageImpl<>(List.of(new CommentResponse(1001L, 100L, 1000L, "내용입니다 열글자 이상", false, 3L, "o", false, java.time.LocalDateTime.of(2026, 1, 1, 0, 0), java.time.LocalDateTime.of(2026, 1, 1, 0, 0))), pageable, 1));

        // when
        Page<CommentResponse> result = commentService.getReplies(100L, 1000L, pageable);

        // then
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).hasSize(1);
        verify(commentRepository).findRepliesByParentId(1000L, pageable);
    }

    @Test
    @DisplayName("다른 게시글의 댓글이면 COMMENT_NOT_FOUND이고 대댓글을 조회하지 않는다")
    void getReplies_otherPost() {
        // given
        Pageable pageable = PageRequest.of(0, 10);
        given(commentRepository.existsByIdAndPostId(1000L, 999L)).willReturn(false);

        // when & then
        assertThatThrownBy(() -> commentService.getReplies(999L, 1000L, pageable))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        verify(commentRepository, never()).findRepliesByParentId(any(), any());
    }

    @Test
    @DisplayName("없는 댓글 id면 COMMENT_NOT_FOUND이고 대댓글을 조회하지 않는다")
    void getReplies_commentNotFound() {
        // given
        Pageable pageable = PageRequest.of(0, 10);
        given(commentRepository.existsByIdAndPostId(5555L, 100L)).willReturn(false);

        // when & then
        assertThatThrownBy(() -> commentService.getReplies(100L, 5555L, pageable))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        verify(commentRepository, never()).findRepliesByParentId(any(), any());
    }

    @Test
    @DisplayName("등록 횟수 한도를 넘으면 429(c010)이고 게시글 락·저장을 하지 않는다")
    void addComment_rateLimited() {
        TestAuth.login(1L, Role.USER);
        org.mockito.Mockito.doThrow(CommentException.createRateLimited()).when(commentCreateRateLimiter).check(1L);

        assertThatThrownBy(() -> commentService.addComment(1L, CommentCreate.builder().content("0123456789").build()))
                .isInstanceOfSatisfying(CommentException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_CREATE_RATE_LIMITED));
        org.mockito.Mockito.verifyNoInteractions(postRepository, commentRepository);
        verify(transaction, never()).execute(any());   // 429면 DB 트랜잭션(연결)을 시작하지 않는다
    }
}
