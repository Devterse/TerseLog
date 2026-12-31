package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.comment.constants.CommentCode;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.service.CommentCreateRateLimiter;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.constants.PostCode;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostDraftSave;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.request.PostSearchAll;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

/** 나만 보기 글이 작성자에게만 보이는지, 남에게(비로그인·회원·관리자) 새는 곳이 없는지 실제 DB로 확인한다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, PostService.class, PostImageLinker.class, PostDraftService.class, CommentService.class})
class PrivatePostDbTest {

    /** 작성자가 아닌 사람 */
    enum Stranger { ANONYMOUS, MEMBER, ADMIN }

    private static final Pageable PAGE = PageRequest.of(0, 10);

    @Autowired EntityManager em;
    @Autowired ApplicationEventPublisher events;
    @Autowired PostService postService;
    @Autowired PostDraftService draftService;
    @Autowired CommentService commentService;
    @Autowired PostRepository postRepository;
    @MockitoBean PostViewRepository postViewRepository;
    @MockitoBean PostCreateRateLimiter postCreateRateLimiter;
    @MockitoBean CommentCreateRateLimiter commentCreateRateLimiter;

    User author;
    User other;
    Board board;
    Long publicId;
    Long secretId;
    Long commentId;
    final String marker = "m" + UUID.randomUUID();

    @BeforeEach
    void setUp() {
        author = newUser();
        other = newUser();
        board = Board.builder().name("b" + UUID.randomUUID()).description("d").build();
        em.persist(board);
        publicId = persistPost("공개", PostVisibility.PUBLIC);
        secretId = persistPost("비밀", PostVisibility.PRIVATE);
        // 공개였을 때 other가 단 댓글
        Comment comment = Comment.builder().post(em.getReference(Post.class, secretId)).user(other).content("전에 단 댓글").build();
        em.persist(comment);
        commentId = comment.getId();
        flushAndClear();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
    }

    private Long persistPost(String title, PostVisibility visibility) {
        Post post = Post.builder().title(title).content("본문 " + marker).board(board).user(author).visibility(visibility).build();
        em.persist(post);
        return post.getId();
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private void loginAs(Stranger stranger) {
        switch (stranger) {
            case ANONYMOUS -> SecurityContextHolder.clearContext();
            case MEMBER -> TestAuth.login(other.getId(), Role.USER);
            case ADMIN -> TestAuth.login(other.getId(), Role.ADMIN);
        }
    }

    private void loginAuthor() {
        TestAuth.login(author.getId(), Role.USER);
    }

    private Page<PostSummaryResponse> list(PostSearch search) {
        return postService.getList(board.getId(), search, PAGE);
    }

    private PostEdit edit(PostVisibility visibility) {
        return PostEdit.builder().title("고침").content("고친 본문").boardId(board.getId()).visibility(visibility).build();
    }

    private PostVisibility visibilityOf(Long postId) {
        flushAndClear();
        return em.find(Post.class, postId).getVisibility();
    }

    private static void assertPostNotFound(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_NOT_FOUND));
    }

    @ParameterizedTest
    @EnumSource(Stranger.class)
    @DisplayName("남에게는 목록·검색·전체 개수에 나오지 않는다")
    void hiddenFromList(Stranger stranger) {
        loginAs(stranger);

        for (PostSearch search : List.of(PostSearch.builder().build(), PostSearch.builder().keyValue("본문").build())) {
            Page<PostSummaryResponse> page = list(search);
            assertThat(page.getContent()).extracting(PostSummaryResponse::getId).containsExactly(publicId);
            assertThat(page.getTotalElements()).isEqualTo(1);
        }
        assertThat(list(PostSearch.builder().keyValue("비밀").build()).getContent()).isEmpty();
    }

    // 다른 테스트가 남긴 글이 섞이지 않게 이 테스트에만 있는 본문으로 찾는다
    private Page<PostSummaryResponse> searchAll(String keyword) {
        return postService.getAll(PostSearchAll.builder().keyValue(keyword).build(), PAGE);
    }

    @ParameterizedTest
    @EnumSource(Stranger.class)
    @DisplayName("남에게는 모든 게시판의 새 글·검색·전체 개수에도 나오지 않는다")
    void hiddenFromAllBoards(Stranger stranger) {
        loginAs(stranger);

        assertThat(searchAll(null).getContent()).extracting(PostSummaryResponse::getId).contains(publicId).doesNotContain(secretId);
        Page<PostSummaryResponse> found = searchAll(marker);
        assertThat(found.getContent()).extracting(PostSummaryResponse::getId).containsExactly(publicId);
        assertThat(found.getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("작성자에게는 모든 게시판의 새 글과 검색에 내 나만 보기 글도 나온다")
    void authorSeesSecretInAllBoards() {
        loginAuthor();

        assertThat(searchAll(null).getContent()).extracting(PostSummaryResponse::getId).contains(publicId, secretId);
        assertThat(searchAll(marker).getContent()).extracting(PostSummaryResponse::getId).containsExactlyInAnyOrder(publicId, secretId);
    }

    @ParameterizedTest
    @EnumSource(Stranger.class)
    @DisplayName("남이 주소로 열면 없는 글과 같은 404이고 조회 기록도 남지 않는다")
    void hiddenFromDetail(Stranger stranger) {
        loginAs(stranger);

        assertPostNotFound(() -> postService.get(secretId, "127.0.0.1"));
        assertPostNotFound(() -> postService.getWithoutView(secretId));
        assertPostNotFound(() -> postService.getAdjacent(secretId));
        assertPostNotFound(() -> commentService.getParentComments(secretId, PAGE));
        assertThat(postService.getAdjacent(publicId).getNext()).isNull();
        assertThatThrownBy(() -> commentService.getReplies(secretId, commentId, PAGE)).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_NOT_FOUND));
        verifyNoInteractions(postViewRepository);
    }

    @ParameterizedTest
    @EnumSource(value = Stranger.class, names = {"MEMBER", "ADMIN"})
    @DisplayName("남은 고치거나 지우거나 댓글을 쓸 수 없고, 403이 아니라 404라 글이 있는지도 모른다")
    void strangersCannotChange(Stranger stranger) {
        loginAs(stranger);

        assertPostNotFound(() -> postService.edit(secretId, edit(null)));
        assertPostNotFound(() -> postService.delete(secretId));
        assertPostNotFound(() -> commentService.addComment(secretId, CommentCreate.builder().content("댓글").build()));
        assertPostNotFound(() -> commentService.edit(secretId, commentId, new CommentEdit("고친 댓글")));
        assertPostNotFound(() -> commentService.delete(secretId, commentId));
    }

    @Test
    @DisplayName("작성자는 목록·조회·댓글을 그대로 쓴다")
    void authorSeesAll() {
        loginAuthor();

        Page<PostSummaryResponse> page = list(PostSearch.builder().build());
        assertThat(page.getContent()).extracting(PostSummaryResponse::getVisibility)
                .containsExactlyInAnyOrder(PostVisibility.PRIVATE, PostVisibility.PUBLIC);
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(postService.getWithoutView(secretId).getVisibility()).isEqualTo(PostVisibility.PRIVATE);
        assertThat(postService.getAdjacent(publicId).getNext().getId()).isEqualTo(secretId);
        assertThat(commentService.getParentComments(secretId, PAGE).getTotalElements()).isEqualTo(1);
        assertThat(commentService.addComment(secretId, CommentCreate.builder().content("내 메모").build())).isNotNull();
    }

    @Test
    @DisplayName("공개 범위를 생략하면 등록은 공개, 수정은 지금 값을 유지하고, 작성자는 둘 사이를 바꿀 수 있다")
    void visibilityOnSaveAndEdit() {
        loginAuthor();

        Long saved = postService.save(board.getId(), PostCreate.builder().title("t").content("c").build());
        Long secret = postService.save(board.getId(), PostCreate.builder().title("t").content("c").visibility(PostVisibility.PRIVATE).build());
        assertThat(visibilityOf(saved)).isEqualTo(PostVisibility.PUBLIC);
        assertThat(visibilityOf(secret)).isEqualTo(PostVisibility.PRIVATE);

        postService.edit(secret, edit(null));
        assertThat(visibilityOf(secret)).isEqualTo(PostVisibility.PRIVATE);
        postService.edit(secret, edit(PostVisibility.PUBLIC));
        assertThat(visibilityOf(secret)).isEqualTo(PostVisibility.PUBLIC);
        postService.edit(secret, edit(PostVisibility.PRIVATE));
        assertThat(visibilityOf(secret)).isEqualTo(PostVisibility.PRIVATE);
    }

    @Test
    @DisplayName("관리자는 남의 공개 글을 고칠 수 있지만 나만 보기로 바꾸지는 못한다")
    void adminCannotChangeVisibility() {
        loginAs(Stranger.ADMIN);

        assertThatThrownBy(() -> postService.edit(publicId, edit(PostVisibility.PRIVATE))).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(PostCode.POST_UPDATE_FORBIDDEN));
        postService.edit(publicId, edit(PostVisibility.PUBLIC));
        flushAndClear();
        assertThat(em.find(Post.class, publicId).getTitle()).isEqualTo("고침");
    }

    @Test
    @DisplayName("임시저장이 나만 보기를 기억하고, 값을 보내지 않는 수정은 그대로 둔다")
    void draftKeepsVisibility() {
        loginAuthor();
        Long plain = draftService.save(PostDraftSave.builder().title("").content("").build());
        Long secret = draftService.save(PostDraftSave.builder().title("").content("").visibility(PostVisibility.PRIVATE).build());

        draftService.edit(secret, PostDraftSave.builder().title("t").content("c").build());
        flushAndClear();

        assertThat(draftService.get(plain).getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        assertThat(draftService.get(secret).getVisibility()).isEqualTo(PostVisibility.PRIVATE);
    }

    @Test
    @DisplayName("탈퇴하면 나만 보기 글과 그 댓글만 지우고, 공개 글과 남의 글은 남긴다")
    void withdrawalDeletesPrivatePosts() {
        Post othersSecret = Post.builder().title("남").content("c").board(em.getReference(Board.class, board.getId()))
                .user(em.getReference(User.class, other.getId())).visibility(PostVisibility.PRIVATE).build();
        em.persist(othersSecret);
        flushAndClear();

        events.publishEvent(new UserWithdrawnEvent(author.getId()));
        flushAndClear();

        assertThat(postRepository.existsById(secretId)).isFalse();
        assertThat(em.find(Comment.class, commentId)).isNull();
        assertThat(postRepository.existsById(publicId)).isTrue();
        assertThat(postRepository.existsById(othersSecret.getId())).isTrue();
    }
}
