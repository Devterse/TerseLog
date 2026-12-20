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

    private List<String> indexColumns(String name) {
        return jdbc.queryForList(
                "SELECT column_name FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                        + "AND index_name = ? ORDER BY seq_in_index", String.class, name);
    }
}
