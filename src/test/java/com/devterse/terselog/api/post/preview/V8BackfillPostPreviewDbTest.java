package com.devterse.terselog.api.post.preview;

import db.migration.V8__backfill_post_preview;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.api.migration.Context;
import org.hibernate.Session;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

import org.springframework.context.annotation.Import;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * V8 백필 마이그레이션의 배치 처리를 확인한다. 로컬 MariaDB 필요.
 * 실제 tb_post(성능 측정 데이터 포함)는 건드리지 않도록 같은 연결의 임시 테이블(tb_post_v8)에 행을 만들고,
 * 마이그레이션이 준비하는 SQL의 테이블 이름만 임시 테이블로 바꿔 실행한다. 임시 테이블은 연결 범위라 다른 연결에서 보이지 않는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class})
class V8BackfillPostPreviewDbTest {

    private static final String TEMP_TABLE = "tb_post_v8";

    @Autowired EntityManager em;

    // 임시 테이블 준비 -> 행 삽입 -> V8 실행 -> id별 preview 반환
    private Map<Long, String> migrate(Map<Long, String> contentsById) {
        Map<Long, String> result = new HashMap<>();
        em.unwrap(Session.class).doWork(connection -> {
            try (Statement st = connection.createStatement()) {
                st.execute("CREATE TEMPORARY TABLE " + TEMP_TABLE + " LIKE tb_post");
                st.execute("ALTER TABLE " + TEMP_TABLE + " AUTO_INCREMENT = 1");
            }
            try {
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO " + TEMP_TABLE + " (id, title, content, like_cnt, view_cnt, comment_cnt, board_id, user_id) VALUES (?, 't', ?, 0, 0, 0, 1, 1)")) {
                    contentsById.forEach((id, content) -> {
                        try {
                            insert.setLong(1, id);
                            insert.setString(2, content);
                            insert.addBatch();
                        } catch (java.sql.SQLException e) {
                            throw new IllegalStateException(e);
                        }
                    });
                    insert.executeBatch();
                }

                Context context = mock(Context.class);
                when(context.getConnection()).thenReturn(redirectToTempTable(connection));
                new V8__backfill_post_preview().migrate(context);

                try (Statement st = connection.createStatement();
                     ResultSet rs = st.executeQuery("SELECT id, preview FROM " + TEMP_TABLE)) {
                    while (rs.next()) {
                        result.put(rs.getLong(1), rs.getString(2));
                    }
                }
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            } finally {
                try (Statement st = connection.createStatement()) {
                    st.execute("DROP TEMPORARY TABLE IF EXISTS " + TEMP_TABLE);
                }
            }
        });
        return result;
    }

    // prepareStatement의 SQL에서 tb_post를 임시 테이블로 바꾸는 연결
    private static Connection redirectToTempTable(Connection real) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    try {
                        if (method.getName().equals("prepareStatement") && args != null && args[0] instanceof String sql) {
                            args[0] = sql.replace("tb_post", TEMP_TABLE);
                        }
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Test
    @DisplayName("빈 테이블에서는 아무것도 하지 않고 끝난다")
    void emptyTable() {
        assertThat(migrate(Map.of())).isEmpty();
    }

    @Test
    @DisplayName("본문으로 미리보기를 채우고, 계산 결과가 빈 글은 빈 문자열로 남긴다")
    void fillsPreview_andKeepsEmptyForImageOnly() {
        Map<Long, String> contents = Map.of(
                1L, "# 제목\n\n**본문** 입니다",
                2L, "![a](https://x.com/a.png)\n```\ncode\n```",
                3L, "가".repeat(500));

        Map<Long, String> result = migrate(contents);

        assertThat(result.get(1L)).isEqualTo("제목 본문 입니다");
        assertThat(result.get(2L)).isEmpty();
        assertThat(result.get(3L)).isEqualTo("가".repeat(PostPreview.MAX_LENGTH));
    }

    @Test
    @DisplayName("배치 크기(1,000행)와 그 +1행(1,001행)에서도 모든 행을 처리한다")
    void batchBoundaries() {
        for (int rows : new int[]{1000, 1001, 2000, 2001}) {
            Map<Long, String> contents = new HashMap<>();
            for (long id = 1; id <= rows; id++) {
                contents.put(id, "글 " + id);
            }

            Map<Long, String> result = migrate(contents);

            assertThat(result).hasSize(rows);
            for (long id = 1; id <= rows; id++) {
                assertThat(result.get(id)).as("rows=%d id=%d", rows, id).isEqualTo("글 " + id);
            }
        }
    }

    @Test
    @DisplayName("본문 앞 1,000자(코드 포인트) 경계의 이모지는 앞부분 안에 있으면 반으로 잘리지 않고, 계산 결과가 PostPreview.from(전체 본문)과 같다")
    void sourceBoundary_sameAsFullContent() {
        String atBoundary = "a".repeat(PostPreview.SOURCE_LENGTH - 1) + "😀" + "b".repeat(50);
        String shortWithEmoji = "가".repeat(99) + "😀😀" + "나".repeat(1500);
        String afterBoundary = " ".repeat(PostPreview.SOURCE_LENGTH) + "숨은 글";   // 앞부분이 공백뿐 -> 빈 문자열
        Map<Long, String> contents = Map.of(1L, atBoundary, 2L, shortWithEmoji, 3L, afterBoundary);

        Map<Long, String> result = migrate(contents);

        assertThat(result.get(1L)).isEqualTo(PostPreview.from(atBoundary));
        assertThat(result.get(2L)).isEqualTo(PostPreview.from(shortWithEmoji)).endsWith("😀");
        assertThat(result.get(3L)).isEqualTo(PostPreview.from(afterBoundary)).isEmpty();
    }
}
