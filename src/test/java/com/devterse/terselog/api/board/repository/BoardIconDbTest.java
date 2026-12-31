package com.devterse.terselog.api.board.repository;

import com.devterse.terselog.api.board.constants.BoardIcon;
import com.devterse.terselog.api.board.constants.BoardWritePermission;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/** DB의 ENUM 목록에 빠진 아이콘이 없는지 확인. 상수만 추가하고 마이그레이션을 빠뜨리면 실패한다. 테스트 전용 MariaDB 필요, 롤백된다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class BoardIconDbTest {

    @Autowired EntityManager em;

    @ParameterizedTest
    @EnumSource(BoardIcon.class)
    @DisplayName("고를 수 있는 아이콘은 모두 DB에 저장된다")
    void everyIcon_isStored(BoardIcon icon) {
        // given
        Board board = Board.builder().name("icon-" + icon).description("desc")
                .writePermission(BoardWritePermission.USER).icon(icon).build();
        em.persist(board);
        em.flush();
        em.clear();

        // when
        Board found = em.find(Board.class, board.getId());

        // then
        assertThat(found.getIcon()).isEqualTo(icon);
    }
}
