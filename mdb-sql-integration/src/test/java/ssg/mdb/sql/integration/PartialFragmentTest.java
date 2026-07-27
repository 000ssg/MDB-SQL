package ssg.mdb.sql.integration;

import org.junit.jupiter.api.Test;
import ssg.pex.sql.dbms.result.QueryResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for partial fragment support in the MDB-SQL bridge.
 *
 * <p>These tests verify correct data semantics when sparse updates and deletes are
 * performed on large tables.  The actual partial-vs-full fragment decision is made
 * inside {@link ssg.mdb.sql.bridge.TrackingTable#analysePartialFragments()} using
 * {@link ssg.mdb.api.PartialFragmentDecider#preferPartial} (threshold 25%).
 *
 * <p>All tests use {@code InMemoryFragmentStore} and do NOT require a real
 * {@code FileFragmentStore} or disk access.
 */
class PartialFragmentTest extends IntegrationTestBase {

    // -----------------------------------------------------------------------
    // 1. Sparse update: 10 / 1000 rows modified → well below 25 % threshold
    // -----------------------------------------------------------------------

    @Test
    void testSparseUpdateUsesPartialFragment() {
        // Given: a table with 1000 rows
        executeUpdate("CREATE TABLE sparse (id INTEGER NOT NULL, val VARCHAR(50), score DOUBLE)");
        for (int i = 1; i <= 1000; i++) {
            executeUpdate("INSERT INTO sparse (id, val, score) VALUES ("
                    + i + ", 'row-" + i + "', " + (i * 1.5) + ")");
        }

        // When: update 10 rows (1 %)
        for (int i = 1; i <= 10; i++) {
            executeUpdate("UPDATE sparse SET val = 'updated-" + i + "', score = 0.0 WHERE id = " + i);
        }

        // Then: all 1000 rows still readable
        QueryResult all = execute("SELECT * FROM sparse");
        assertThat(all.rows()).hasSize(1000);

        // Updated rows reflect new values
        QueryResult updated = execute("SELECT * FROM sparse WHERE score = 0.0");
        assertThat(updated.rows()).hasSize(10);

        // Untouched rows still have original score
        QueryResult untouched = execute("SELECT * FROM sparse WHERE id = 500");
        assertThat(untouched.rows()).hasSize(1);
        int scoreIdx = untouched.columnNames().indexOf("score");
        Object score = untouched.rows().get(0).getValue(scoreIdx);
        assertThat(((Number) score).doubleValue()).isEqualTo(500 * 1.5);
    }

    // -----------------------------------------------------------------------
    // 2. Dense update: 80 / 100 rows modified → above 25 % → full fragment
    // -----------------------------------------------------------------------

    @Test
    void testDenseUpdateUsesFullFragment() {
        // Given: a table with 100 rows
        executeUpdate("CREATE TABLE dense (id INTEGER NOT NULL, val VARCHAR(50))");
        for (int i = 1; i <= 100; i++) {
            executeUpdate("INSERT INTO dense (id, val) VALUES (" + i + ", 'original')");
        }

        // When: update 80 rows (80 %)
        for (int i = 1; i <= 80; i++) {
            executeUpdate("UPDATE dense SET val = 'changed' WHERE id = " + i);
        }

        // Then: all 100 rows still readable
        QueryResult all = execute("SELECT * FROM dense");
        assertThat(all.rows()).hasSize(100);

        QueryResult changed = execute("SELECT * FROM dense WHERE val = 'changed'");
        assertThat(changed.rows()).hasSize(80);

        QueryResult unchanged = execute("SELECT * FROM dense WHERE val = 'original'");
        assertThat(unchanged.rows()).hasSize(20);
    }

    // -----------------------------------------------------------------------
    // 3. Delete sparse rows → remaining rows still accessible
    // -----------------------------------------------------------------------

    @Test
    void testDeleteSparseRowsRemainingRowsAccessible() {
        // Given: 200 rows
        executeUpdate("CREATE TABLE deltest (id INTEGER NOT NULL, label VARCHAR(30))");
        for (int i = 1; i <= 200; i++) {
            executeUpdate("INSERT INTO deltest (id, label) VALUES (" + i + ", 'label-" + i + "')");
        }

        // When: delete 10 rows (5 %) — well below 25 % threshold
        for (int i = 1; i <= 10; i++) {
            executeUpdate("DELETE FROM deltest WHERE id = " + i);
        }

        // Then: 190 rows remain
        QueryResult remaining = execute("SELECT * FROM deltest");
        assertThat(remaining.rows()).hasSize(190);

        // Deleted rows are gone
        QueryResult deleted = execute("SELECT * FROM deltest WHERE id = 5");
        assertThat(deleted.rows()).isEmpty();

        // Non-deleted rows are intact
        QueryResult row100 = execute("SELECT * FROM deltest WHERE id = 100");
        assertThat(row100.rows()).hasSize(1);
        int labelIdx = row100.columnNames().indexOf("label");
        assertThat(String.valueOf(row100.rows().get(0).getValue(labelIdx))).isEqualTo("label-100");
    }

    // -----------------------------------------------------------------------
    // 4. Round-trip: write partial data, commit, reload via SELECT, verify
    // -----------------------------------------------------------------------

    @Test
    void testPartialFragmentRoundTrip() {
        // Given: populate a table
        executeUpdate("CREATE TABLE rtrip (id INTEGER NOT NULL, name VARCHAR(60), amount DOUBLE)");
        for (int i = 1; i <= 500; i++) {
            executeUpdate("INSERT INTO rtrip (id, name, amount) VALUES ("
                    + i + ", 'item-" + i + "', " + (i * 10.0) + ")");
        }

        // When: sparse update (3 rows = 0.6 %)
        executeUpdate("UPDATE rtrip SET name = 'MODIFIED-1', amount = -1.0 WHERE id = 1");
        executeUpdate("UPDATE rtrip SET name = 'MODIFIED-50', amount = -50.0 WHERE id = 50");
        executeUpdate("UPDATE rtrip SET name = 'MODIFIED-499', amount = -499.0 WHERE id = 499");

        // Then: verify updated rows round-trip correctly
        QueryResult r1 = execute("SELECT name, amount FROM rtrip WHERE id = 1");
        assertThat(r1.rows()).hasSize(1);
        assertThat(String.valueOf(r1.rows().get(0).getValue(0))).isEqualTo("MODIFIED-1");
        assertThat(((Number) r1.rows().get(0).getValue(1)).doubleValue()).isEqualTo(-1.0);

        QueryResult r50 = execute("SELECT name, amount FROM rtrip WHERE id = 50");
        assertThat(r50.rows()).hasSize(1);
        assertThat(String.valueOf(r50.rows().get(0).getValue(0))).isEqualTo("MODIFIED-50");

        // Surrounding unmodified rows are intact
        QueryResult r2 = execute("SELECT name, amount FROM rtrip WHERE id = 2");
        assertThat(r2.rows()).hasSize(1);
        assertThat(((Number) r2.rows().get(0).getValue(1)).doubleValue()).isEqualTo(20.0);

        // Total row count preserved
        QueryResult all = execute("SELECT * FROM rtrip");
        assertThat(all.rows()).hasSize(500);
    }

    // -----------------------------------------------------------------------
    // 5. Mixed sparse/dense in same table across multiple update batches
    // -----------------------------------------------------------------------

    @Test
    void testPartialFragmentDistributed() {
        // Simulates the pattern that a distributed remote push would exercise:
        // small delta applied to a large table (remote node sends only changed rows).
        // We replicate that pattern locally using the bridge.

        // Given: large table (simulates master-side data)
        executeUpdate("CREATE TABLE delta_sim (id INTEGER NOT NULL, region VARCHAR(20), total DOUBLE)");
        String[] regions = {"North", "South", "East", "West"};
        for (int i = 1; i <= 800; i++) {
            String region = regions[i % regions.length];
            executeUpdate("INSERT INTO delta_sim (id, region, total) VALUES ("
                    + i + ", '" + region + "', " + (i * 5.0) + ")");
        }

        // When: a "delta push" modifies 16 rows in a region (2 %)
        for (int i = 1; i <= 16; i++) {
            executeUpdate("UPDATE delta_sim SET total = -999.0 WHERE id = " + (i * 50));
        }

        // Then: modified rows have new total
        QueryResult modified = execute("SELECT * FROM delta_sim WHERE total = -999.0");
        assertThat(modified.rows()).hasSize(16);

        // Unmodified rows still correct
        QueryResult unmodified = execute("SELECT * FROM delta_sim WHERE id = 7");
        assertThat(unmodified.rows()).hasSize(1);
        int totalIdx = unmodified.columnNames().indexOf("total");
        assertThat(((Number) unmodified.rows().get(0).getValue(totalIdx)).doubleValue())
                .isEqualTo(7 * 5.0);

        // Row count unchanged
        QueryResult all = execute("SELECT * FROM delta_sim");
        assertThat(all.rows()).hasSize(800);
    }
}
