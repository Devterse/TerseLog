package com.devterse.terselog.api.image.repository;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.ImageReferenceConfig;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.service.ImageReferenceChecker;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostDraft;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 테스트 전용 MariaDB가 필요하다. V5(tb_image) 매핑·정리 조회·본문 사용 여부 확인(ImageReferenceConfig)을 확인한다. 테스트 후 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, ImageReferenceConfig.class})
class ImageRepositoryDbTest {

    @Autowired EntityManager em;
    @Autowired ImageRepository imageRepository;
    @Autowired ImageReferenceChecker referenceChecker;

    User user;

    @BeforeEach
    void setUp() {
        String u = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(Role.USER)).build());
        em.flush();
    }

    private Image save(String name) {
        return imageRepository.saveAndFlush(Image.builder().storedName(name).userId(user.getId()).build());
    }

    private static String newName() {
        return UUID.randomUUID() + ".png";
    }

    @Test
    @DisplayName("저장 이름으로 찾고, 같은 저장 이름은 유니크 제약으로 막는다")
    void findByStoredName_andUnique() {
        String name = newName();
        Image saved = save(name);

        assertThat(imageRepository.findByStoredName(name)).get().extracting(Image::getId).isEqualTo(saved.getId());
        assertThatThrownBy(() -> save(name)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("정리 조회는 기준 시각 전 이미지를 id 순서로 limit개씩, 마지막 id 다음부터 읽는다")
    void findOlderThan_pagesById() {
        Image a = save(newName());
        Image b = save(newName());
        Image c = save(newName());
        LocalDateTime future = LocalDateTime.now().plusDays(2);

        List<Image> first = imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(a.getId() - 1, future, Limit.of(2));
        List<Image> next = imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(b.getId(), future, Limit.of(2));
        List<Image> none = imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(a.getId() - 1, LocalDateTime.now().minusDays(2), Limit.of(2));

        assertThat(first).extracting(Image::getId).containsExactly(a.getId(), b.getId());
        assertThat(next).extracting(Image::getId).startsWith(c.getId());
        assertThat(none).isEmpty();
    }

    @Test
    @DisplayName("게시글 본문에 저장 이름이 들어 있으면 사용 중이다")
    void referenceChecker_searchesPostContent() {
        String used = newName();
        Board board = Board.builder().name("b").description("d").build();
        em.persist(board);
        em.persist(Post.builder().title("t").content("본문 ![](https://api.example.com/images/" + used + ")").board(board).user(user).build());
        em.flush();

        assertThat(referenceChecker.isUsedInPost(used)).isTrue();
        assertThat(referenceChecker.isUsedInDraft(used)).isFalse();
        assertThat(referenceChecker.isUsedInPost(newName())).isFalse();
    }

    @Test
    @DisplayName("임시저장 본문에 저장 이름이 들어 있으면 임시저장에서 사용 중이다")
    void referenceChecker_searchesDraftContent() {
        String used = newName();
        em.persist(PostDraft.builder().title("").content("![](/images/" + used + ")").user(user).build());
        em.flush();

        assertThat(referenceChecker.isUsedInDraft(used)).isTrue();
        assertThat(referenceChecker.isUsedInPost(used)).isFalse();
    }
}
