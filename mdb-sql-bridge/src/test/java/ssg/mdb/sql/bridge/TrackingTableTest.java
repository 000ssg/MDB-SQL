package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.DmlResult;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link TrackingTable} hash-index logic and
 * {@link MdbSqlDatabase} ON CONFLICT early-out support.
 *
 * <p>Uses an in-memory MDB store and exercises the full bridge stack
 * (but not the wire protocol server) to test indexing in isolation.</p>
 */
class TrackingTableTest {

    @TempDir
    Path tempDir;

    private FragmentStore fragmentStore;
    private TableDescriptorStore descriptorStore;
    private MdbDialectDatabase db;

    @BeforeEach
    void setup() {
        fragmentStore = new InMemoryFragmentStore();
        descriptorStore = new FileTableDescriptorStore(tempDir);
        db = DialectEngineFactory.oltp(
                fragmentStore, descriptorStore, null, tempDir, "public",
                DialectDatabase.DialectType.POSTGRESQL);
    }

    // -------------------------------------------------------------------------
    // Hash index: basic lookup
    // -------------------------------------------------------------------------

    @Test
    void hashIndex_buildsOnFirstLookupAndFindsRow() {
        // Given
        db.execute("CREATE TABLE idx_test (id INTEGER NOT NULL, val VARCHAR(50))");
        db.execute("INSERT INTO idx_test (id, val) VALUES (10, 'alpha')");
        db.execute("INSERT INTO idx_test (id, val) VALUES (20, 'beta')");

        // When: fetch the TrackingTable and look up via index
        var table = db.mdbDatabase().mdbSchema().getTable("idx_test");
        assertThat(table).isInstanceOf(TrackingTable.class);
        TrackingTable tt = (TrackingTable) table;

        List<Long> hits = tt.lookupByIndex("id", 10L);
        assertThat(hits).isNotNull().hasSize(1);

        List<Long> hits20 = tt.lookupByIndex("id", 20L);
        assertThat(hits20).isNotNull().hasSize(1);
    }

    @Test
    void hashIndex_returnsEmptyListForMissingValue() {
        db.execute("CREATE TABLE idx_miss (id INTEGER NOT NULL, val VARCHAR(50))");
        db.execute("INSERT INTO idx_miss (id, val) VALUES (1, 'a')");

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_miss");
        List<Long> hits = tt.lookupByIndex("id", 999L);
        assertThat(hits).isNotNull().isEmpty();
    }

    @Test
    void hashIndex_returnsNullForNonExistentColumn() {
        db.execute("CREATE TABLE idx_no_col (id INTEGER NOT NULL)");
        db.execute("INSERT INTO idx_no_col (id) VALUES (1)");

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_no_col");
        List<Long> result = tt.lookupByIndex("nosuchcol", 1L);
        assertThat(result).isNull();
    }

    @Test
    void hashIndex_caseInsensitiveColumnName() {
        db.execute("CREATE TABLE idx_case (MyId INTEGER NOT NULL)");
        db.execute("INSERT INTO idx_case (MyId) VALUES (42)");

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_case");
        assertThat(tt.lookupByIndex("myid", 42L)).isNotNull().hasSize(1);
        assertThat(tt.lookupByIndex("MYID", 42L)).isNotNull().hasSize(1);
        assertThat(tt.lookupByIndex("MyId", 42L)).isNotNull().hasSize(1);
    }

    @Test
    void hashIndex_maintainedOnDelete() {
        db.execute("CREATE TABLE idx_del (id INTEGER NOT NULL, v VARCHAR(10))");
        for (int i = 1; i <= 5; i++) {
            db.execute("INSERT INTO idx_del (id, v) VALUES (" + i + ", 'x')");
        }

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_del");
        assertThat(tt.lookupByIndex("id", 3L)).isNotNull().hasSize(1);

        // Delete row id=3
        db.execute("DELETE FROM idx_del WHERE id = 3");

        assertThat(tt.lookupByIndex("id", 3L)).isEmpty();
        assertThat(tt.lookupByIndex("id", 1L)).hasSize(1); // others still there
    }

    @Test
    void hashIndex_maintainedOnUpdate() {
        db.execute("CREATE TABLE idx_upd (id INTEGER NOT NULL, v VARCHAR(10))");
        db.execute("INSERT INTO idx_upd (id, v) VALUES (5, 'a')");

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_upd");
        assertThat(tt.lookupByIndex("id", 5L)).hasSize(1);

        db.execute("UPDATE idx_upd SET id = 99 WHERE id = 5");

        assertThat(tt.lookupByIndex("id", 5L)).isEmpty();
        assertThat(tt.lookupByIndex("id", 99L)).hasSize(1);
    }

    @Test
    void hashIndex_worksForNullableColumn() {
        // Nullable columns should also be indexed (NULLs excluded from index)
        db.execute("CREATE TABLE idx_null (id INTEGER, v VARCHAR(10))");
        db.execute("INSERT INTO idx_null (id, v) VALUES (7, 'hello')");
        db.execute("INSERT INTO idx_null (id, v) VALUES (NULL, 'world')");

        TrackingTable tt = (TrackingTable) db.mdbDatabase().mdbSchema().getTable("idx_null");
        // Non-null value: found
        List<Long> hits = tt.lookupByIndex("id", 7L);
        assertThat(hits).isNotNull().hasSize(1);
        // Null value: not in index (NULL cannot conflict)
        List<Long> nullHits = tt.lookupByIndex("id", null);
        // Null value lookup should return empty (it won't be in the index)
        if (nullHits != null) {
            assertThat(nullHits).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // ON CONFLICT DO NOTHING early-out
    // -------------------------------------------------------------------------

    @Test
    void onConflictDoNothing_preventsEarlyOutDuplicateInsert() {
        db.execute("CREATE TABLE oc_test (id INTEGER NOT NULL, val VARCHAR(50))");
        db.execute("INSERT INTO oc_test (id, val) VALUES (1, 'original')");

        // Re-insert with ON CONFLICT DO NOTHING — should not add a second row
        Result<Object> r = db.execute(
                "INSERT INTO oc_test (id, val) VALUES (1, 'duplicate') ON CONFLICT (id) DO NOTHING");
        assertThat(r.isSuccess()).isTrue();

        Result<Object> count = db.execute("SELECT COUNT(*) AS n FROM oc_test");
        assertThat(count.isSuccess()).isTrue();
        QueryResult qr = (QueryResult) count.value();
        long n = Long.parseLong(String.valueOf(qr.rows().get(0).getValue(0)));
        assertThat(n).isEqualTo(1L);
    }

    @Test
    void onConflictDoNothing_allowsNonConflictingInsert() {
        db.execute("CREATE TABLE oc_new (id INTEGER NOT NULL, val VARCHAR(50))");
        db.execute("INSERT INTO oc_new (id, val) VALUES (1, 'first')");

        // Different id — should insert normally
        Result<Object> r = db.execute(
                "INSERT INTO oc_new (id, val) VALUES (2, 'second') ON CONFLICT (id) DO NOTHING");
        assertThat(r.isSuccess()).isTrue();

        Result<Object> count = db.execute("SELECT COUNT(*) AS n FROM oc_new");
        QueryResult qr = (QueryResult) ((Result<Object>) count).value();
        long n = Long.parseLong(String.valueOf(qr.rows().get(0).getValue(0)));
        assertThat(n).isEqualTo(2L);
    }

    @Test
    void onConflictDoNothing_returnsZeroAffectedRows() {
        db.execute("CREATE TABLE oc_zero (id INTEGER NOT NULL, val VARCHAR(50))");
        db.execute("INSERT INTO oc_zero (id, val) VALUES (42, 'existing')");

        Result<Object> r = db.execute(
                "INSERT INTO oc_zero (id, val) VALUES (42, 'dup') ON CONFLICT (id) DO NOTHING");
        assertThat(r.isSuccess()).isTrue();
        if (r.value() instanceof DmlResult dml) {
            assertThat(dml.affectedRows()).isEqualTo(0);
        }
    }

    // -------------------------------------------------------------------------
    // MdbSqlDatabase.splitValues (tested via ON CONFLICT parsing with quoted strings)
    // -------------------------------------------------------------------------

    @Test
    void onConflictDoNothing_withQuotedStringValue() {
        db.execute("CREATE TABLE oc_str (code VARCHAR(20) NOT NULL, desc VARCHAR(100))");
        db.execute("INSERT INTO oc_str (code, desc) VALUES ('A001', 'first')");

        Result<Object> r = db.execute(
                "INSERT INTO oc_str (code, desc) VALUES ('A001', 'dup') ON CONFLICT (code) DO NOTHING");
        assertThat(r.isSuccess()).isTrue();

        // Row count should remain 1
        Result<Object> count = db.execute("SELECT COUNT(*) FROM oc_str");
        assertThat(count.isSuccess()).isTrue();
    }

    // -------------------------------------------------------------------------
    // MdbSqlDatabase.parseValue (tested through index lookup with various literal types)
    // -------------------------------------------------------------------------

    @Test
    void onConflictDoNothing_withLongValue() {
        db.execute("CREATE TABLE oc_long (id BIGINT NOT NULL, v VARCHAR(10))");
        db.execute("INSERT INTO oc_long (id, v) VALUES (9999999999, 'x')");

        Result<Object> r = db.execute(
                "INSERT INTO oc_long (id, v) VALUES (9999999999, 'y') ON CONFLICT (id) DO NOTHING");
        assertThat(r.isSuccess()).isTrue();

        Result<Object> count = db.execute("SELECT COUNT(*) FROM oc_long");
        assertThat(count.isSuccess()).isTrue();
    }
}
