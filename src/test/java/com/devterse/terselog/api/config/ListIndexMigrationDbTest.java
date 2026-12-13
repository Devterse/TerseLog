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
    @DisplayName("V2 목록 인덱스 5개가 이름과 컬럼 순서대로 존재한다")
    void listIndexesExist() {
        Map<String, List<String>> expected = Map.of(
                "idx_post_board_created", List.of("board_id", "create_at", "id"),
                "idx_post_user_created", List.of("user_id", "create_at", "id"),
                "idx_comment_post_parent_created", List.of("post_id", "parent_id", "create_at", "id"),
                "idx_comment_parent_created", List.of("parent_id", "create_at", "id"),
                "idx_comment_user_deleted_created", List.of("user_id", "deleted", "create_at", "id"));

        expected.forEach((name, columns) -> {
            List<String> actual = jdbc.queryForList(
                    "SELECT column_name FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                            + "AND index_name = ? ORDER BY seq_in_index", String.class, name);
            assertThat(actual).as(name).containsExactlyElementsOf(columns);
        });
    }
}
