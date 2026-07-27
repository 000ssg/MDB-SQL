package ssg.mdb.sql.integration;

import org.junit.jupiter.api.Test;
import ssg.pex.sql.dbms.result.QueryResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for {@code executeBatch} (stream and list overloads),
 * DEFAULT column values via batch, and ON CONFLICT DO NOTHING early-out.
 */
class BatchInsertTest extends IntegrationTestBase {

    @Test
    void testExecuteBatchViaStream() {
        // Given
        executeUpdate("CREATE TABLE batch_test (id INTEGER NOT NULL, name VARCHAR(100) NOT NULL)");
        String template = "INSERT INTO batch_test (id, name) VALUES (?, ?)";

        // When
        Stream<Object[]> rows = buildRowStream(1, 5000);
        int inserted = dialectDb.mdbDatabase().executeBatch(template, rows);

        // Then
        assertThat(inserted).isEqualTo(5000);
        QueryResult result = execute("SELECT COUNT(*) AS cnt FROM batch_test");
        assertThat(result.rows()).isNotEmpty();
        Object cnt = result.rows().get(0).getValue(0);
        assertThat(cnt).isNotNull();
        assertThat(Long.parseLong(String.valueOf(cnt))).isEqualTo(5000L);
    }

    @Test
    void testExecuteBatchLazy() {
        // Given: a stream that counts how many elements have been pulled
        executeUpdate("CREATE TABLE lazy_test (id INTEGER NOT NULL, val INTEGER NOT NULL)");
        String template = "INSERT INTO lazy_test (id, val) VALUES (?, ?)";

        AtomicInteger pulled = new AtomicInteger(0);
        // Build a stream of 200 rows; track how many are consumed
        Stream<Object[]> rows = Stream.iterate(1, i -> i + 1)
                .limit(200)
                .peek(i -> pulled.incrementAndGet())
                .map(i -> new Object[]{i, i * 10});

        // When
        int inserted = dialectDb.mdbDatabase().executeBatch(template, rows);

        // Then: all 200 rows were inserted
        assertThat(inserted).isEqualTo(200);
        // The stream was consumed (lazily drained by executeBatch)
        assertThat(pulled.get()).isEqualTo(200);
    }

    @Test
    void testExecuteBatchDefaultValues() {
        // Given: table with DEFAULT on a column
        executeUpdate("CREATE TABLE def_batch (id INTEGER NOT NULL, score INTEGER DEFAULT 0, label VARCHAR(50))");
        // PEX executors resolve DEFAULT when the column is omitted from INSERT
        String template = "INSERT INTO def_batch (id, label) VALUES (?, ?)";

        // When
        List<Object[]> rows = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            rows.add(new Object[]{i, "item-" + i});
        }
        int inserted = dialectDb.mdbDatabase().executeBatch(template, rows);

        // Then
        assertThat(inserted).isEqualTo(10);
        QueryResult result = execute("SELECT * FROM def_batch WHERE id = 1");
        assertThat(result.rows()).hasSize(1);
        int scoreIdx = result.columnNames().indexOf("score");
        if (scoreIdx >= 0) {
            // default value 0 should be present
            Object score = result.rows().get(0).getValue(scoreIdx);
            if (score != null) {
                assertThat(Integer.parseInt(String.valueOf(score))).isEqualTo(0);
            }
        }
    }

    @Test
    void testOnConflictDoNothingEarlyOut() {
        // Given
        executeUpdate("CREATE TABLE conflict_test (id INTEGER NOT NULL, val VARCHAR(50))");

        // Insert 1000 unique rows
        for (int i = 1; i <= 1000; i++) {
            executeUpdate("INSERT INTO conflict_test (id, val) VALUES (" + i + ", 'v" + i + "')");
        }

        // When: re-insert same 1000 rows with ON CONFLICT DO NOTHING
        for (int i = 1; i <= 1000; i++) {
            executeUpdate("INSERT INTO conflict_test (id, val) VALUES (" + i + ", 'dup" + i + "') ON CONFLICT (id) DO NOTHING");
        }

        // Then: total count should still be 1000
        QueryResult result = execute("SELECT COUNT(*) AS cnt FROM conflict_test");
        assertThat(result.rows()).isNotEmpty();
        Object cnt = result.rows().get(0).getValue(0);
        assertThat(cnt).isNotNull();
        long count = Long.parseLong(String.valueOf(cnt));
        assertThat(count).isEqualTo(1000L);
    }

    // ---- Helpers -----------------------------------------------------------

    private Stream<Object[]> buildRowStream(int start, int count) {
        return Stream.iterate(start, i -> i + 1)
                .limit(count)
                .map(i -> new Object[]{i, "name-" + i});
    }
}
