package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.service.BoardService;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.constants.PostCode;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostDraftSave;
import com.devterse.terselog.api.post.dto.response.PostDraftResponse;
import com.devterse.terselog.api.post.dto.response.PostDraftSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostDraft;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostDraftRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 임시저장을 실제 JPA·MariaDB 제약으로 확인한다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, PostDraftService.class, PostService.class, PostImageLinker.class, BoardService.class})
class PostDraftDbTest {

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired PostDraftService draftService;
    @Autowired PostDraftRepository draftRepository;
    @Autowired PostService postService;
    @Autowired BoardService boardService;
    @MockitoBean PostViewRepository postViewRepository;
    @MockitoBean PostCreateRateLimiter postCreateRateLimiter;

    User me;
    User other;
    Board board;

    @BeforeEach
    void setUp() {
        me = newUser();
        other = newUser();
        board = newBoard(BoardWritePermission.USER);
        em.flush();
        TestAuth.login(me.getId(), Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
    }

    private Board newBoard(BoardWritePermission permission) {
        Board created = Board.builder().name("b" + UUID.randomUUID()).description("d").writePermission(permission).build();
        em.persist(created);
        return created;
    }

    private static PostDraftSave request(String title, String content, Long boardId) {
        return PostDraftSave.builder().title(title).content(content).boardId(boardId).build();
    }

    private Long save(String title, String content, Long boardId) {
        Long id = draftService.save(request(title, content, boardId));
        flushAndClear();
        return id;
    }

    private void persistDrafts(User owner, int count) {
        for (int i = 0; i < count; i++) {
            em.persist(PostDraft.builder().title("t").content("c").user(em.getReference(User.class, owner.getId())).build());
        }
        flushAndClear();
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private static void assertCode(Throwable e, PostCode code) {
        assertThat(e).isInstanceOfSatisfying(PostException.class, ex -> assertThat(ex.getCodeData()).isEqualTo(code));
    }

    @Test
    @DisplayName("저장한 그대로 다시 읽고, 수정하면 제목·본문·게시판이 모두 바뀐다")
    void saveAndEdit() {
        Long id = save("제목", "  본문\n", board.getId());
        PostDraftResponse saved = draftService.get(id);
        assertThat(saved.getTitle()).isEqualTo("제목");
        assertThat(saved.getContent()).isEqualTo("  본문\n");
        assertThat(saved.getBoardId()).isEqualTo(board.getId());

        draftService.edit(id, request("", "**고친** 본문", null));
        flushAndClear();

        PostDraftResponse edited = draftService.get(id);
        assertThat(edited.getTitle()).isEmpty();
        assertThat(edited.getContent()).isEqualTo("**고친** 본문");
        assertThat(edited.getBoardId()).isNull();
        assertThat(draftService.getList()).singleElement().extracting(PostDraftSummaryResponse::getPreview).isEqualTo("고친 본문");
    }

    @Test
    @DisplayName("목록은 내 것만 최근에 저장한 순서로 준다(게시판을 고르지 않은 것 포함)")
    void list_onlyMineRecentFirst() {
        Long first = save("1", "a", board.getId());
        Long second = save("2", "b", null);
        persistDrafts(other, 1);
        draftService.edit(first, request("1 고침", "a", board.getId()));
        flushAndClear();

        List<PostDraftSummaryResponse> list = draftService.getList();

        assertThat(list).extracting(PostDraftSummaryResponse::getId).containsExactly(first, second);
        assertThat(list).extracting(PostDraftSummaryResponse::getBoardName).containsExactly(board.getName(), null);
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    @DisplayName("남의 임시저장은 관리자라도 조회·수정·삭제할 수 없다(404)")
    void othersDraft_notFound(Role role) {
        Long id = save("비밀", "내용", null);
        TestAuth.login(other.getId(), role);

        assertThatThrownBy(() -> draftService.get(id)).satisfies(e -> assertCode(e, PostCode.POST_DRAFT_NOT_FOUND));
        assertThatThrownBy(() -> draftService.edit(id, request("x", "x", null)))
                .satisfies(e -> assertCode(e, PostCode.POST_DRAFT_NOT_FOUND));
        assertThatThrownBy(() -> draftService.delete(id)).satisfies(e -> assertCode(e, PostCode.POST_DRAFT_NOT_FOUND));
        assertThat(draftRepository.findById(id)).get().extracting(PostDraft::getTitle).isEqualTo("비밀");
    }

    @Test
    @DisplayName("한도까지 저장되고 넘으면 409, 있던 것은 계속 고칠 수 있다. 한도는 회원마다 따로 센다")
    void save_limit() {
        persistDrafts(me, PostDraft.MAX_PER_USER - 1);
        Long last = save("마지막", "c", null);

        assertThatThrownBy(() -> save("넘침", "c", null)).satisfies(e -> assertCode(e, PostCode.POST_DRAFT_LIMIT_EXCEEDED));
        draftService.edit(last, request("고침", "c", null));
        TestAuth.login(other.getId(), Role.USER);
        assertThat(save("다른 회원", "c", null)).isNotNull();
    }

    @Test
    @DisplayName("게시하면 글이 등록되고 그 임시저장만 지워진다")
    void publish_deletesDraft() {
        Long draftId = save("제목", "본문", board.getId());
        Long kept = save("다른 글", "본문", null);

        Long postId = postService.save(board.getId(), PostCreate.builder().title("제목").content("본문").draftId(draftId).build());
        flushAndClear();

        assertThat(em.find(Post.class, postId)).isNotNull();
        assertThat(draftService.getList()).extracting(PostDraftSummaryResponse::getId).containsExactly(kept);
    }

    @Test
    @DisplayName("게시할 때 남의 임시저장 id를 주면 글은 등록되고 남의 임시저장은 남는다")
    void publish_ignoresOthersDraft() {
        Long draftId = save("내 것", "본문", null);
        TestAuth.login(other.getId(), Role.USER);

        postService.save(board.getId(), PostCreate.builder().title("t").content("c").draftId(draftId).build());
        flushAndClear();

        assertThat(draftRepository.existsById(draftId)).isTrue();
    }

    @Test
    @DisplayName("쓸 수 없는 게시판이라 게시가 거절되면 임시저장이 남는다")
    void publishForbidden_keepsDraft() {
        Board notice = newBoard(BoardWritePermission.ADMIN);
        Long draftId = save("제목", "본문", notice.getId());

        assertThatThrownBy(() -> postService.save(notice.getId(), PostCreate.builder().title("t").content("c").draftId(draftId).build()))
                .satisfies(e -> assertCode(e, PostCode.POST_WRITE_FORBIDDEN));

        assertThat(draftRepository.existsById(draftId)).isTrue();
    }

    @Test
    @DisplayName("임시저장이 고른 게시판도 지울 수 있고, 임시저장은 게시판 없이 남는다")
    void deleteBoard_keepsDraftWithoutBoard() {
        Long draftId = save("제목", "본문", board.getId());

        boardService.delete(board.getId());
        flushAndClear();

        assertThat(draftService.get(draftId).getBoardId()).isNull();
        assertThat(draftService.getList()).singleElement().extracting(PostDraftSummaryResponse::getBoardName).isNull();
    }

    @Test
    @DisplayName("탈퇴하면 그 회원의 임시저장만 모두 지워진다")
    void withdraw_deletesDrafts() {
        persistDrafts(me, 2);
        persistDrafts(other, 1);

        events.publishEvent(new UserWithdrawnEvent(me.getId()));

        assertThat(draftRepository.countByUserId(me.getId())).isZero();
        assertThat(draftRepository.countByUserId(other.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("목록 쿼리는 (user_id, update_at, id) 인덱스 순서로 읽어 따로 정렬하지 않는다")
    void list_usesIndex() {
        persistDrafts(me, 10);
        persistDrafts(other, 20);

        List<Map<String, Object>> plan = jdbc.queryForList("""
                EXPLAIN SELECT d.id, d.title, d.preview, b.id, b.name, d.update_at FROM tb_post_draft d
                LEFT JOIN tb_board b ON b.id = d.board_id WHERE d.user_id = ? ORDER BY d.update_at DESC, d.id DESC""", me.getId());

        assertThat(plan.getFirst().get("key")).isEqualTo("idx_post_draft_user_updated");
        assertThat(String.valueOf(plan.getFirst().get("Extra"))).doesNotContain("filesort");
    }
}
