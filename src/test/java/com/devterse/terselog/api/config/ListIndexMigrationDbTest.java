package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V2__list_indexes.sql 결과 확인. 로컬 MariaDB가 필요하다(Flyway 적용된 DB). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.context.annotation.Import({com.devterse.terselog.api.config.QueryDslConfig.class, com.devterse.terselog.api.config.JpaAuditingConfig.class})
class ListIndexMigrationDbTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("V2 목록 인덱스 3개가 이름과 컬럼 순서대로 존재한다")
    void listIndexesExist() {
        Map<String, List<String>> expected = Map.of(
                "idx_post_board_created", List.of("board_id", "create_at", "id"),
                        "idx_comment_post_parent_created", List.of("post_id", "parent_id", "create_at", "id"),
                "idx_comment_parent_created", List.of("parent_id", "create_at", "id"));

        expected.forEach((name, columns) -> {
            List<String> actual = jdbc.queryForList(
                    "SELECT column_name FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                            + "AND index_name = ? ORDER BY seq_in_index", String.class, name);
            assertThat(actual).as(name).containsExactlyElementsOf(columns);
        });
    }

    @Test
    @DisplayName("V4: 내 글·내 댓글 전용 인덱스는 없고, FK용 idx_post_user·idx_comment_user는 남아 있다")
    void myListIndexesDropped_fkIndexesKept() {
        assertThat(indexColumns("idx_post_user_created")).isEmpty();
        assertThat(indexColumns("idx_comment_user_deleted_created")).isEmpty();
        assertThat(indexColumns("idx_post_user")).containsExactly("user_id");
        assertThat(indexColumns("idx_comment_user")).containsExactly("user_id");
    }

    @Test
    @DisplayName("V11: 복합 인덱스가 덮는 FK 단일 인덱스는 없고, 복합 인덱스와 FK 제약은 남아 있다")
    void redundantFkIndexesDropped_fkConstraintsKept() {
        assertThat(indexColumns("idx_post_board")).isEmpty();
        assertThat(indexColumns("idx_comment_post")).isEmpty();
        assertThat(indexColumns("idx_comment_parent")).isEmpty();
        assertThat(indexColumns("idx_post_board_created")).first().isEqualTo("board_id");
        assertThat(indexColumns("idx_comment_post_parent_created")).first().isEqualTo("post_id");
        assertThat(indexColumns("idx_comment_parent_created")).first().isEqualTo("parent_id");

        List<String> fks = jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.REFERENTIAL_CONSTRAINTS "
                        + "WHERE constraint_schema = DATABASE()", String.class);
        assertThat(fks).contains("fk_post_board", "fk_comment_post", "fk_comment_parent");
    }

    @Test
    @DisplayName("V12: 좋아요 테이블·like_cnt 컬럼과 그 정렬 인덱스는 없고, 조회수·댓글순·최근순 인덱스와 fk_post_board는 남아 있다")
    void likesDropped() {
        Integer likeTables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES WHERE table_schema = DATABASE() AND table_name = 'tb_post_like'",
                Integer.class);
        assertThat(likeTables).isZero();
        List<String> postColumns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.COLUMNS WHERE table_schema = DATABASE() AND table_name = 'tb_post'",
                String.class);
        assertThat(postColumns).contains("comment_cnt", "view_cnt").doesNotContain("like_cnt");
        assertThat(indexColumns("idx_post_board_like_cnt")).isEmpty();
        assertThat(indexColumns("idx_post_board_view_cnt")).containsExactly("board_id", "view_cnt", "id");
        assertThat(indexColumns("idx_post_board_comment_cnt")).containsExactly("board_id", "comment_cnt", "id");
        assertThat(indexColumns("idx_post_board_created")).containsExactly("board_id", "create_at", "id");
        List<String> fks = jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE constraint_schema = DATABASE()",
                String.class);
        assertThat(fks).contains("fk_post_board").doesNotContain("fk_post_like_post", "fk_post_like_user");
    }

    private List<String> indexColumns(String name) {
        return jdbc.queryForList(
                "SELECT column_name FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                        + "AND index_name = ? ORDER BY seq_in_index", String.class, name);
    }
}
