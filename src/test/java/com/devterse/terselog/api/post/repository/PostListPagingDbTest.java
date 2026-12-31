package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.constants.PostSearchType;
import com.devterse.terselog.api.post.constants.PostSortType;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;

import static com.devterse.terselog.api.post.entity.QPost.post;
import static org.assertj.core.api.Assertions.assertThat;

/** 목록(한 쿼리·두 단계 경로 공통)의 결과 id 목록·순서·페이지 정보를 확인한다. 테스트 전용 MariaDB 필요, 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
abstract class PostListPagingDbTest {

    private static final DateTimeFormatter CREATE_AT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired PostRepository postRepository;

    Statistics stats() {
        Statistics stats = em.unwrap(Session.class).getSessionFactory().getStatistics();
        stats.setStatisticsEnabled(true);
        return stats;
    }

    Board board;
    User user;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        board = newBoard("a" + u);
    }

    private Board newBoard(String name) {
        Board b = Board.builder().name("board" + name).description("desc").build();
        em.persist(b);
        return b;
    }

    private Post save(Board b, String title, String content, int comment, int view, String createAt) {
        Post p = Post.builder().title(title).content(content).board(b).user(user).build();
        em.persist(p);
        em.flush();
        // 엔티티의 createAt은 updatable=false지만 QueryDSL 벌크 UPDATE에는 적용되지 않아 과거 시각을 넣을 수 있다
        query.update(post)
                .set(post.commentCnt, comment).set(post.viewCnt, view)
                .set(post.createAt, LocalDateTime.parse(createAt, CREATE_AT_FORMAT))
                .where(post.id.eq(p.getId())).execute();
        return p;
    }

    private Page<PostSummaryResponse> list(Board b, PostSearch search, int page, int size) {
        em.flush();
        em.clear();
        return postRepository.getList(b.getId(), search, PageRequest.of(page, size), null);
    }

    private static List<Long> ids(Page<PostSummaryResponse> page) {
        return page.getContent().stream().map(PostSummaryResponse::getId).toList();
    }

    /** 같은 값(동순위)이 섞인 글 7개를 만든다. 기대 순서는 정렬 키 내림차순, 같으면 id 내림차순이다. */
    List<Post> seedTies() {
        String t1 = "2026-01-01 00:00:00", t2 = "2026-01-02 00:00:00";
        return List.of(
                save(board, "p1", "c", 2, 3, t1),
                save(board, "p2", "c", 2, 3, t1),
                save(board, "p3", "c", 0, 9, t2),
                save(board, "p4", "c", 0, 9, t2),
                save(board, "p5", "c", 7, 3, t1),
                save(board, "p6", "c", 2, 1, t2),
                save(board, "p7", "c", 2, 9, t1));
    }

    private void assertSorted(PostSortType type, Comparator<Post> key) {
        List<Post> posts = seedTies();
        List<Long> expected = posts.stream()
                .sorted(key.thenComparing(Post::getId, Comparator.reverseOrder()))
                .map(Post::getId).toList();
        PostSearch search = PostSearch.builder().sortType(type).build();

        Page<PostSummaryResponse> p0 = list(board, search, 0, 3);
        Page<PostSummaryResponse> p1 = list(board, search, 1, 3);
        Page<PostSummaryResponse> p2 = list(board, search, 2, 3);

        assertThat(ids(p0)).isEqualTo(expected.subList(0, 3));
        assertThat(ids(p1)).isEqualTo(expected.subList(3, 6));
        assertThat(ids(p2)).isEqualTo(expected.subList(6, 7));
        assertThat(p2.getTotalElements()).isEqualTo(7);
    }

    private static Comparator<Post> desc(ToIntFunction<Post> f) {
        return Comparator.comparingInt(f).reversed();
    }

    @Test
    @DisplayName("최근순은 create_at 내림차순, 동순위는 id 내림차순이다")
    void sort_recent() {
        // 같은 시각 그룹: t2(p3,p4,p6) -> t1(나머지). 시각은 save 인자와 같은 값을 id로 구분한다.
        assertSorted(PostSortType.RECENT, Comparator.comparing((Post p) -> p.getTitle().matches("p[346]") ? 1 : 0).reversed());
    }

    @Test
    @DisplayName("댓글순은 comment_cnt 내림차순, 동순위는 id 내림차순이다")
    void sort_comment() {
        assertSorted(PostSortType.COMMENT, desc(p -> commentOf(p.getTitle())));
    }

    @Test
    @DisplayName("조회순은 view_cnt 내림차순, 동순위는 id 내림차순이다")
    void sort_hits() {
        assertSorted(PostSortType.HITS, desc(p -> viewOf(p.getTitle())));
    }

    private static int commentOf(String t) { return new int[]{2, 2, 0, 0, 7, 2, 2}[t.charAt(1) - '1']; }
    private static int viewOf(String t) { return new int[]{3, 3, 9, 9, 3, 1, 9}[t.charAt(1) - '1']; }

    @Test
    @DisplayName("검색: TITLE은 제목만, CONTENT는 본문만, 타입 없이는 둘 중 하나라도 맞으면 찾는다(대소문자 무시)")
    void search_types() {
        String t = "2026-01-01 00:00:00";
        Post inTitle = save(board, "Hello title", "x", 0, 0, t);
        Post inContent = save(board, "x", "say hello", 0, 0, t);
        Post none = save(board, "x", "x", 0, 0, t);

        Page<PostSummaryResponse> title = list(board, PostSearch.builder().searchType(PostSearchType.TITLE).keyValue("hello").build(), 0, 10);
        Page<PostSummaryResponse> content = list(board, PostSearch.builder().searchType(PostSearchType.CONTENT).keyValue("hello").build(), 0, 10);
        Page<PostSummaryResponse> both = list(board, PostSearch.builder().keyValue("hello").build(), 0, 10);

        assertThat(ids(title)).containsExactly(inTitle.getId());
        assertThat(ids(content)).containsExactly(inContent.getId());
        assertThat(ids(both)).containsExactly(inContent.getId(), inTitle.getId());
        assertThat(both.getTotalElements()).isEqualTo(2);
        assertThat(ids(both)).doesNotContain(none.getId());
    }

    @Test
    @DisplayName("게시판을 정하지 않으면 모든 게시판의 글을 최근순으로 주고, 검색도 모든 게시판에서 한다")
    void allBoards() {
        String marker = "k" + UUID.randomUUID();
        Board other = newBoard("z" + UUID.randomUUID());
        Post old = save(board, "옛글", marker, 9, 9, "2026-01-01 00:00:00");
        Post latest = save(other, marker, "x", 0, 0, "2026-01-03 00:00:00");
        Post middle = save(board, "가운데", marker, 0, 0, "2026-01-02 00:00:00");
        PostSearch search = PostSearch.builder().keyValue(marker).build();
        em.flush();
        em.clear();

        Page<PostSummaryResponse> first = postRepository.getList(null, search, PageRequest.of(0, 2), null);
        Page<PostSummaryResponse> second = postRepository.getList(null, search, PageRequest.of(1, 2), null);

        assertThat(ids(first)).containsExactly(latest.getId(), middle.getId());
        assertThat(first.getContent().getFirst().getBoard().getId()).isEqualTo(other.getId());
        assertThat(ids(second)).containsExactly(old.getId());
        assertThat(first.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("마지막 페이지가 덜 차면 남은 글만 오고 전체 건수가 맞다")
    void lastPage_partial() {
        List<Post> posts = seedTies();

        Page<PostSummaryResponse> last = list(board, PostSearch.builder().build(), 1, 5);

        assertThat(last.getContent()).hasSize(2);
        assertThat(last.getTotalElements()).isEqualTo(posts.size());
        assertThat(last.getTotalPages()).isEqualTo(2);
        assertThat(last.isLast()).isTrue();
    }

    @Test
    @DisplayName("범위를 넘는 페이지는 빈 content이고 전체 건수는 유지된다(쿼리 2개)")
    void outOfRange_emptyAndNoSecondQuery() {
        seedTies();
        Statistics stats = em.unwrap(Session.class).getSessionFactory().getStatistics();
        stats.setStatisticsEnabled(true);
        em.flush();
        em.clear();
        stats.clear();

        Page<PostSummaryResponse> page = postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(5, 3), null);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(7);
        // 목록 조회(한 쿼리 또는 id 고르기) + count. 두 단계의 본 조회는 ids가 비면 생략된다
        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("글 없는 게시판의 목록은 빈 content이고 쿼리는 한 번뿐이다(count 생략)")
    void emptyBoard() {
        Statistics stats = em.unwrap(Session.class).getSessionFactory().getStatistics();
        stats.setStatisticsEnabled(true);
        em.flush();
        em.clear();
        stats.clear();

        Page<PostSummaryResponse> page = postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(0, 10), null);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 게시판의 글은 섞이지 않는다")
    void otherBoard_notMixed() {
        Board other = newBoard("o" + UUID.randomUUID().toString().substring(0, 6));
        Post mine = save(board, "mine", "c", 9, 9, "2026-01-01 00:00:00");
        save(other, "theirs", "c", 99, 99, "2026-02-01 00:00:00");

        Page<PostSummaryResponse> page = list(board, PostSearch.builder().sortType(PostSortType.COMMENT).build(), 0, 10);

        assertThat(ids(page)).containsExactly(mine.getId());
        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getBoard().getId()).isEqualTo(board.getId());
    }
}
