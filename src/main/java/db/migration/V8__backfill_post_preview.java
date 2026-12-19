package db.migration;

import com.devterse.terselog.api.post.preview.PostPreview;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * V7에서 추가한 {@code tb_post.preview}를 기존 글의 본문으로 채운다. 미리보기 생성 규칙(정규식)이 Java에 있어 SQL 대신 Java 마이그레이션으로 둔다.
 * <p>
 * id 순 키셋 페이징으로 {@link #BATCH_SIZE}행씩 읽고(전체를 메모리에 올리지 않음) JDBC batch로 UPDATE한다.
 * 본문은 미리보기 계산에 쓰는 앞부분({@link PostPreview#SOURCE_LENGTH}자)만 DB에서 잘라 읽는다(utf8mb4 SUBSTRING은 코드 포인트 단위라
 * {@link PostPreview#from}의 앞부분 자르기와 결과가 같다). 계산 결과가 빈 문자열이면(앞부분이 이미지·코드 블록뿐) 기본값 그대로 둔다.
 * <p>
 * Flyway가 한 번만 실행하고 이력 테이블 락으로 여러 인스턴스의 동시 실행을 막는다. 위치는 Flyway 기본 location
 * ({@code classpath:db/migration})이 Java 마이그레이션을 찾는 패키지 {@code db.migration}이다.
 * 이 클래스는 실행 시점의 {@link PostPreview}를 쓰므로, 나중에 생성 규칙을 바꾸면 기존 글은 새 V{n} 마이그레이션으로 다시 계산한다.
 */
public class V8__backfill_post_preview extends BaseJavaMigration {

    private static final int BATCH_SIZE = 1000;
    private static final int V7_COLUMN_LENGTH = 100;   // V7__post_preview.sql의 VARCHAR(100). 이 마이그레이션 시점의 값으로 고정한다
    private static final String SELECT_SQL =
            "SELECT id, SUBSTRING(content, 1, " + PostPreview.SOURCE_LENGTH + ") FROM tb_post WHERE id > ? ORDER BY id LIMIT ?";
    private static final String UPDATE_SQL = "UPDATE tb_post SET preview = ? WHERE id = ?";

    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        try (PreparedStatement select = connection.prepareStatement(SELECT_SQL);
             PreparedStatement update = connection.prepareStatement(UPDATE_SQL)) {
            long lastId = 0;
            int read;
            do {
                select.setLong(1, lastId);
                select.setInt(2, BATCH_SIZE);
                read = 0;
                try (ResultSet rows = select.executeQuery()) {
                    while (rows.next()) {
                        read++;
                        lastId = rows.getLong(1);
                        String preview = fitColumn(PostPreview.from(rows.getString(2)));
                        if (!preview.isEmpty()) {
                            update.setString(1, preview);
                            update.setLong(2, lastId);
                            update.addBatch();
                        }
                    }
                }
                update.executeBatch();
            } while (read == BATCH_SIZE);
        }
    }

    // V7이 만든 컬럼 길이로 자른다. 나중에 PostPreview.MAX_LENGTH를 늘리고 컬럼을 넓혀도, V7 이하에서 한꺼번에 올리는 DB에서
    // 이 마이그레이션이 VARCHAR(100)보다 긴 값을 쓰다 실패하지 않게 한다(그 DB의 값은 재계산 V{n}이 다시 맞춘다)
    private static String fitColumn(String preview) {
        if (preview.codePointCount(0, preview.length()) <= V7_COLUMN_LENGTH) {
            return preview;
        }
        return preview.substring(0, preview.offsetByCodePoints(0, V7_COLUMN_LENGTH));
    }
}
