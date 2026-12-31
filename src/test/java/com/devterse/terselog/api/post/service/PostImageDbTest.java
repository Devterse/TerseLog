package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.ImageReferenceConfig;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.image.service.ImageReferenceChecker;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.support.TestAuth;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 글에 넣은 이미지가 글의 공개 범위를 따르는지 실제 DB로 확인한다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, ImageReferenceConfig.class, PostService.class, PostImageLinker.class})
class PostImageDbTest {

    @Autowired EntityManager em;
    @Autowired PostService postService;
    @Autowired ImageReferenceChecker checker;
    @MockitoBean PostViewRepository postViewRepository;
    @MockitoBean PostCreateRateLimiter postCreateRateLimiter;

    Long author;
    Long other;
    Long boardId;
    final String image = UUID.randomUUID() + ".png";

    @BeforeEach
    void setUp() {
        author = newUser();
        other = newUser();
        Board board = Board.builder().name("b" + UUID.randomUUID()).description("d").build();
        em.persist(board);
        em.flush();
        boardId = board.getId();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Long newUser() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build()).getId();
    }

    private static String contentWith(String name) {
        return "본문 ![](https://api.example.com/images/" + name + ") 같은 이미지 ![](/images/" + name + ")";
    }

    private Long write(Long userId, String content, PostVisibility visibility) {
        TestAuth.login(userId, Role.USER);
        Long id = postService.save(boardId, PostCreate.builder().title("t").content(content).visibility(visibility).build());
        flushAndClear();
        return id;
    }

    private void edit(Long editor, Role role, Long postId, String content, PostVisibility visibility) {
        TestAuth.login(editor, role);
        postService.edit(postId, PostEdit.builder().title("t").content(content).boardId(boardId).visibility(visibility).build());
        flushAndClear();
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private boolean isPublic(Long uploader) {
        return checker.isShownInPost(image, uploader, null);
    }

    @Test
    @DisplayName("공개 글의 이미지는 모두에게, 나만 보기 글의 이미지는 작성자에게만 보인다")
    void followsVisibility() {
        write(author, contentWith(image), PostVisibility.PRIVATE);

        assertThat(isPublic(author)).isFalse();
        assertThat(checker.isShownInPost(image, author, other)).isFalse();
        assertThat(checker.isShownInPost(image, author, author)).isTrue();

        write(author, contentWith(image), PostVisibility.PUBLIC);

        assertThat(isPublic(author)).isTrue();
    }

    @Test
    @DisplayName("공개 글을 나만 보기로 바꾸면 이미지도 바로 숨고, 되돌리면 다시 보인다")
    void followsVisibilityChange() {
        Long id = write(author, contentWith(image), PostVisibility.PUBLIC);

        edit(author, Role.USER, id, contentWith(image), PostVisibility.PRIVATE);
        assertThat(isPublic(author)).isFalse();

        edit(author, Role.USER, id, contentWith(image), PostVisibility.PUBLIC);
        assertThat(isPublic(author)).isTrue();
    }

    @Test
    @DisplayName("본문에서 이미지를 빼거나 글을 지우면 더는 보이지 않는다")
    void removedFromContentOrPost() {
        Long edited = write(author, contentWith(image), PostVisibility.PUBLIC);
        edit(author, Role.USER, edited, "이미지 없음", null);
        assertThat(isPublic(author)).isFalse();

        Long deleted = write(author, contentWith(image), PostVisibility.PUBLIC);
        assertThat(isPublic(author)).isTrue();
        postService.delete(deleted);
        flushAndClear();
        assertThat(isPublic(author)).isFalse();
    }

    @Test
    @DisplayName("남의 이미지 주소를 자기 공개 글에 넣어도 열리지 않는다. 관리자가 그 글을 고쳐도 같다")
    void othersPostCannotPublishImage() {
        write(author, contentWith(image), PostVisibility.PRIVATE);

        Long attack = write(other, contentWith(image), PostVisibility.PUBLIC);
        assertThat(isPublic(author)).isFalse();

        edit(author, Role.ADMIN, attack, contentWith(image) + " 고침", null);
        assertThat(isPublic(author)).isFalse();
    }

    @Test
    @DisplayName("관리자가 남의 글을 고치며 넣은 이미지도 보이고, 작성자가 넣은 이미지는 그대로 보인다")
    void adminAddsImage() {
        Long id = write(author, contentWith(image), PostVisibility.PUBLIC);
        String adminImage = UUID.randomUUID() + ".jpg";

        edit(other, Role.ADMIN, id, contentWith(image) + contentWith(adminImage), null);

        assertThat(isPublic(author)).isTrue();
        assertThat(checker.isShownInPost(adminImage, other, null)).isTrue();
    }
}
