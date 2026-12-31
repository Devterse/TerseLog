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

/** V2__list_indexes.sql 결과 확인. 테스트 전용 MariaDB가 필요하다(Flyway 적용된 DB). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.context.annotation.Import({com.devterse.terselog.api.config.QueryDslConfig.class, com.devterse.terselog.api.config.JpaAuditingConfig.class})
class ListIndexMigrationDbTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("V2 목록 인덱스 3개가 이름과 컬럼 순서대로 존재한다")
    void listIndexesExist() {
        Map<String, List<String>> expected = Map.of(
                "idx_post_board_created", List.of("board_id", "create_at", "id", "visibility", "user_id"),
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
        assertThat(indexColumns("idx_post_board_view_cnt")).containsExactly("board_id", "view_cnt", "id", "visibility", "user_id");
        assertThat(indexColumns("idx_post_board_comment_cnt")).containsExactly("board_id", "comment_cnt", "id", "visibility", "user_id");
        assertThat(indexColumns("idx_post_board_created")).containsExactly("board_id", "create_at", "id", "visibility", "user_id");
        List<String> fks = jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE constraint_schema = DATABASE()",
                String.class);
        assertThat(fks).contains("fk_post_board").doesNotContain("fk_post_like_post", "fk_post_like_user");
    }

    @Test
    @DisplayName("V13: 게시판 이름·설명은 NOT NULL이고 uk_board_name 유니크 인덱스는 유지된다")
    void boardNameDescriptionNotNull_uniqueKept() {
        List<String> notNull = jdbc.queryForList(
                "SELECT column_name FROM information_schema.COLUMNS WHERE table_schema = DATABASE() "
                        + "AND table_name = 'tb_board' AND is_nullable = 'NO' AND column_name IN ('name','description')",
                String.class);
        assertThat(notNull).containsExactlyInAnyOrder("name", "description");
        assertThat(indexColumns("uk_board_name")).containsExactly("name");
        Integer nonUnique = jdbc.queryForObject(
                "SELECT MAX(non_unique) FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                        + "AND index_name = 'uk_board_name'", Integer.class);
        assertThat(nonUnique).isZero();
    }

    @Test
    @DisplayName("V13: 이름 또는 설명이 NULL인 게시판 행은 DB가 거부한다")
    void boardNullNameOrDescription_rejected() {
        String u = java.util.UUID.randomUUID().toString().substring(0, 8);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO tb_board (name, description, write_permission, create_at, update_at) VALUES (NULL, 'd', 'USER', NOW(), NOW())"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO tb_board (name, description, write_permission, create_at, update_at) VALUES ('n" + u + "', NULL, 'USER', NOW(), NOW())"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    @DisplayName("V20: 모든 게시판의 최근순 목록 인덱스가 있다")
    void allBoardsIndexExists() {
        assertThat(indexColumns("idx_post_created")).containsExactly("create_at", "id", "visibility", "user_id");
    }

    private List<String> indexColumns(String name) {
        return jdbc.queryForList(
                "SELECT column_name FROM information_schema.STATISTICS WHERE table_schema = DATABASE() "
                        + "AND index_name = ? ORDER BY seq_in_index", String.class, name);
    }
}
