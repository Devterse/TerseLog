package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.preview.PostPreview;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.PostResponses;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import java.util.Set;
import java.util.UUID;

import static com.devterse.terselog.api.post.entity.QPost.post;
import static org.assertj.core.api.Assertions.assertThat;

/** 목록 DTO 프로젝션(본문 앞 300자 substring)이 전체 본문 기준 미리보기와 같은지 확인. 테스트 전용 MariaDB 필요, 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class PostListProjectionDbTest {

    @Autowired EntityManager em;
    @Autowired JPAQueryFactory query;
    @Autowired PostRepository postRepository;

    Board board;
    User user;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        board = Board.builder().name("board" + u).description("desc").build();
        em.persist(board);
    }

    private Post save(String title, String content) {
        Post p = Post.builder().title(title).content(content).board(board).user(user).build();
        em.persist(p);
        return p;
    }

    private PostSummaryResponse listItem(Long id) {
        em.flush();
        em.clear();
        return postRepository.getList(board.getId(), PostSearch.builder().build(), PageRequest.of(0, 50), null)
                .getContent().stream().filter(r -> r.getId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("긴 본문(이모지·줄바꿈 포함)의 목록 미리보기는 저장된 엔티티의 미리보기와 같다")
    void longContent_samePreview() {
        String content = ("가나다 😀 라마\n바사  아자\r\n차카 " + "😀한글abc ").repeat(600);
        assertThat(content.length()).isGreaterThan(9000);
        Post p = save("long", content);

        PostSummaryResponse item = listItem(p.getId());

        em.clear();
        PostSummaryResponse expected = PostResponses.summary(em.find(Post.class, p.getId()));
        assertThat(item.getPreview()).isEqualTo(expected.getPreview());
        assertThat(item.getPreview().codePointCount(0, item.getPreview().length())).isEqualTo(PostPreview.MAX_LENGTH);
        assertThat(item.getTitle()).isEqualTo("long");
    }

    @Test
    @DisplayName("짧은 본문은 그대로(공백 압축) 미리보기가 되고 게시판·작성자 정보가 채워진다")
    void shortContent_fieldsFilled() {
        Post p = save("short", "첫 줄\n\n둘째   줄");

        PostSummaryResponse item = listItem(p.getId());

        assertThat(item.getPreview()).isEqualTo("첫 줄 둘째 줄");
        assertThat(item.getBoard().getId()).isEqualTo(board.getId());
        assertThat(item.getBoard().getName()).isEqualTo(board.getName());
        assertThat(item.getUser().getId()).isEqualTo(user.getId());
        assertThat(item.getUser().getNickname()).isEqualTo(user.getNickname());
        assertThat(item.getCreateAt()).isNotNull();
    }

    @Test
    @DisplayName("탈퇴한 작성자의 글은 목록에서 '탈퇴한 회원'으로 표시된다")
    void withdrawnAuthor() {
        Post p = save("t", "c");
        em.flush();
        User managed = em.find(User.class, user.getId());
        managed.withdraw();

        PostSummaryResponse item = listItem(p.getId());
        assertThat(item.getUser().getNickname()).isEqualTo("탈퇴한 회원");

    }

    @Test
    @DisplayName("목록은 본문이 아니라 저장된 preview 컬럼을 읽는다")
    void list_readsPreviewColumn() {
        Post p = save("t", "본문에서 계산한 글");
        em.flush();
        query.update(post).set(post.preview, "컬럼 값").where(post.id.eq(p.getId())).execute();

        PostSummaryResponse item = listItem(p.getId());

        assertThat(item.getPreview()).isEqualTo("컬럼 값");
    }

    @Test
    @DisplayName("글을 수정하면 목록의 미리보기도 바뀐다")
    void edit_updatesListPreview() {
        Post p = save("t", "처음 글");
        em.flush();
        p.edit("t", "# 수정한 글", board);

        PostSummaryResponse item = listItem(p.getId());

        assertThat(item.getPreview()).isEqualTo("수정한 글");
    }

    @Test
    @DisplayName("이미지뿐인 글은 빈 미리보기로 저장되고 목록에도 빈 문자열로 나온다")
    void imageOnly_emptyPreviewInList() {
        Post p = save("t", "![a](https://x.com/a.png)");

        PostSummaryResponse item = listItem(p.getId());

        assertThat(item.getPreview()).isEmpty();
    }
}
