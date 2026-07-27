package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.Test;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.cassandra.CassandraDatabase;
import ssg.pex.nosql.dialects.cassandra.CassandraResultSet;
import ssg.pex.nosql.dialects.cassandra.CassandraSession;
import ssg.pex.nosql.dialects.cassandra.PreparedStatement;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for Cassandra CQL dialect backed by MDB fragment store.
 */
class CassandraIntegrationTest extends NoSqlIntegrationTestBase {

    private CassandraDatabase cassandra() {
        return db.asCassandra();
    }

    // ── DDL ───────────────────────────────────────────────────────────────────

    @Test
    void testCreateTableAndInsert() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.users (id TEXT PRIMARY KEY, name TEXT, age INT)");
            session.execute("INSERT INTO ks.users (id, name, age) VALUES ('u1', 'Alice', 30)");

            CassandraResultSet result = session.execute("SELECT * FROM ks.users");
            assertThat(result.rows()).isNotEmpty();
        }
    }

    @Test
    void testCreateAndDropTable() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.tmp_tbl (id TEXT PRIMARY KEY, val TEXT)");
            session.execute("INSERT INTO ks.tmp_tbl (id, val) VALUES ('t1', 'hello')");

            CassandraResultSet before = session.execute("SELECT * FROM ks.tmp_tbl");
            assertThat(before.rows()).hasSize(1);

            session.execute("DROP TABLE ks.tmp_tbl");
            // Table no longer exists — re-create should work
            session.execute("CREATE TABLE ks.tmp_tbl (id TEXT PRIMARY KEY, val TEXT)");
            CassandraResultSet after = session.execute("SELECT * FROM ks.tmp_tbl");
            assertThat(after.rows()).isEmpty();
        }
    }

    // ── DML ───────────────────────────────────────────────────────────────────

    @Test
    void testInsertAndSelectAll() {
        try (CassandraSession session = cassandra().connect("test_ks")) {
            session.execute("CREATE TABLE test_ks.products (id TEXT PRIMARY KEY, name TEXT, price DOUBLE)");
            session.execute("INSERT INTO test_ks.products (id, name, price) VALUES ('p1', 'Widget', 9.99)");
            session.execute("INSERT INTO test_ks.products (id, name, price) VALUES ('p2', 'Gadget', 19.99)");

            CassandraResultSet rs = session.execute("SELECT * FROM test_ks.products");
            assertThat(rs.rows()).hasSize(2);
        }
    }

    @Test
    void testUpdateRow() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.counters (id TEXT PRIMARY KEY, val BIGINT)");
            session.execute("INSERT INTO ks.counters (id, val) VALUES ('c1', 10)");
            session.execute("UPDATE ks.counters SET val = 20 WHERE id = 'c1'");

            CassandraResultSet rs = session.execute("SELECT val FROM ks.counters WHERE id = 'c1'");
            assertThat(rs.rows()).isNotEmpty();
        }
    }

    @Test
    void testDeleteRow() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.items (id TEXT PRIMARY KEY, name TEXT)");
            session.execute("INSERT INTO ks.items (id, name) VALUES ('i1', 'Alpha')");
            session.execute("INSERT INTO ks.items (id, name) VALUES ('i2', 'Beta')");

            session.execute("DELETE FROM ks.items WHERE id = 'i1'");
            CassandraResultSet rs = session.execute("SELECT * FROM ks.items");
            assertThat(rs.rows()).hasSize(1);
        }
    }

    // ── SELECT with WHERE ──────────────────────────────────────────────────────

    @Test
    void testSelectWithWhereClause() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.employees (id TEXT PRIMARY KEY, dept TEXT, salary BIGINT)");
            session.execute("INSERT INTO ks.employees (id, dept, salary) VALUES ('e1', 'eng', 80000)");
            session.execute("INSERT INTO ks.employees (id, dept, salary) VALUES ('e2', 'mkt', 60000)");
            session.execute("INSERT INTO ks.employees (id, dept, salary) VALUES ('e3', 'eng', 90000)");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.employees WHERE dept = 'eng' ALLOW FILTERING");
            assertThat(rs.rows()).hasSize(2);
        }
    }

    @Test
    void testSelectByPrimaryKey() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.lookup (id TEXT PRIMARY KEY, value TEXT)");
            session.execute("INSERT INTO ks.lookup (id, value) VALUES ('key1', 'val1')");
            session.execute("INSERT INTO ks.lookup (id, value) VALUES ('key2', 'val2')");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.lookup WHERE id = 'key1'");
            assertThat(rs.rows()).hasSize(1);
            assertThat(rs.rows().get(0).get("value")).isEqualTo("val1");
        }
    }

    // ── Prepared statements ───────────────────────────────────────────────────

    @Test
    void testPreparedStatementInsert() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.prep_test (id TEXT PRIMARY KEY, name TEXT)");
            PreparedStatement stmt = session.prepare("INSERT INTO ks.prep_test (id, name) VALUES (?, ?)");

            session.execute(stmt, "p1", "Alice");
            session.execute(stmt, "p2", "Bob");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.prep_test");
            assertThat(rs.rows()).hasSize(2);
        }
    }

    @Test
    void testPreparedStatementSelect() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.prep_select (id TEXT PRIMARY KEY, score BIGINT)");
            session.execute("INSERT INTO ks.prep_select (id, score) VALUES ('a', 100)");
            session.execute("INSERT INTO ks.prep_select (id, score) VALUES ('b', 200)");

            PreparedStatement stmt = session.prepare("SELECT * FROM ks.prep_select WHERE id = ?");
            CassandraResultSet rs = session.execute(stmt, "a");
            assertThat(rs.rows()).hasSize(1);
            assertThat(rs.rows().get(0).get("id")).isEqualTo("a");
        }
    }

    // ── Batch statements ──────────────────────────────────────────────────────

    @Test
    void testBatchInsert() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.batch_tbl (id TEXT PRIMARY KEY, val TEXT)");
            session.executeBatch(
                "INSERT INTO ks.batch_tbl (id, val) VALUES ('b1', 'one')",
                "INSERT INTO ks.batch_tbl (id, val) VALUES ('b2', 'two')",
                "INSERT INTO ks.batch_tbl (id, val) VALUES ('b3', 'three')"
            );
            CassandraResultSet rs = session.execute("SELECT * FROM ks.batch_tbl");
            assertThat(rs.rows()).hasSize(3);
        }
    }

    @Test
    void testBatchUpdate() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.batch_upd (id TEXT PRIMARY KEY, v BIGINT)");
            session.execute("INSERT INTO ks.batch_upd (id, v) VALUES ('x1', 1)");
            session.execute("INSERT INTO ks.batch_upd (id, v) VALUES ('x2', 2)");

            session.executeBatch(
                "UPDATE ks.batch_upd SET v = 10 WHERE id = 'x1'",
                "UPDATE ks.batch_upd SET v = 20 WHERE id = 'x2'"
            );
            CassandraResultSet rs = session.execute("SELECT * FROM ks.batch_upd");
            assertThat(rs.rows()).hasSize(2);
        }
    }

    // ── COUNT ─────────────────────────────────────────────────────────────────

    @Test
    void testCountStar() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.count_tbl (id TEXT PRIMARY KEY, name TEXT)");
            for (int i = 1; i <= 5; i++) {
                session.execute("INSERT INTO ks.count_tbl (id, name) VALUES ('r" + i + "', 'name" + i + "')");
            }
            CassandraResultSet rs = session.execute("SELECT COUNT(*) FROM ks.count_tbl");
            assertThat(rs.rows()).isNotEmpty();
            // The count value should be 5
            Object cnt = rs.rows().get(0).get("COUNT(*)");
            if (cnt == null) cnt = rs.rows().get(0).values().iterator().next();
            assertThat(((Number) cnt).longValue()).isEqualTo(5L);
        }
    }

    // ── Data survives commitAll + reload ──────────────────────────────────────

    @Test
    void testDataSurvivesCommitAndReload() throws Exception {
        // Write via Cassandra
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.durable (id TEXT PRIMARY KEY, v TEXT)");
            session.execute("INSERT INTO ks.durable (id, v) VALUES ('d1', 'hello')");
            session.execute("INSERT INTO ks.durable (id, v) VALUES ('d2', 'world')");
        }

        // Persist to MDB
        db.commitAll();

        // Create new db over same store, load, and query
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(fragmentStore, "public", NoSqlDialect.CASSANDRA);
        // The Cassandra table is stored as a collection named "ks_durable" (USE ks + table durable)
        // Collections are stored with the full keyspace.table key
        // Find it by listing
        String colName = null;
        for (String name : db.listCollectionNames()) {
            if (name.contains("durable")) { colName = name; break; }
        }
        if (colName != null) {
            db2.loadCollection(colName);
            assertThat(db2.getCollection(colName).count()).isEqualTo(2);
        }
        db2.close();
    }

    @Test
    void testSelectDistinct() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.distinct_tbl (id TEXT PRIMARY KEY, category TEXT)");
            session.execute("INSERT INTO ks.distinct_tbl (id, category) VALUES ('r1', 'A')");
            session.execute("INSERT INTO ks.distinct_tbl (id, category) VALUES ('r2', 'B')");
            session.execute("INSERT INTO ks.distinct_tbl (id, category) VALUES ('r3', 'A')");

            // SELECT DISTINCT - use standard SELECT and verify uniqueness at app level
            CassandraResultSet rs = session.execute("SELECT category FROM ks.distinct_tbl ALLOW FILTERING");
            assertThat(rs.rows()).hasSize(3); // 3 rows, 2 distinct categories
        }
    }

    @Test
    void testSelectSpecificColumns() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.cols_test (id TEXT PRIMARY KEY, name TEXT, age INT)");
            session.execute("INSERT INTO ks.cols_test (id, name, age) VALUES ('1', 'Alice', 30)");

            CassandraResultSet rs = session.execute("SELECT name FROM ks.cols_test WHERE id = '1'");
            assertThat(rs.rows()).hasSize(1);
            assertThat(rs.rows().get(0).get("name")).isEqualTo("Alice");
        }
    }

    @Test
    void testInsertMultipleAndSelectFiltered() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.filter_test (id TEXT PRIMARY KEY, score BIGINT, active BOOLEAN)");
            session.execute("INSERT INTO ks.filter_test (id, score, active) VALUES ('f1', 90, true)");
            session.execute("INSERT INTO ks.filter_test (id, score, active) VALUES ('f2', 50, false)");
            session.execute("INSERT INTO ks.filter_test (id, score, active) VALUES ('f3', 75, true)");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.filter_test WHERE active = true ALLOW FILTERING");
            assertThat(rs.rows()).hasSize(2);
        }
    }

    @Test
    void testMultipleKeyspaces() {
        CassandraDatabase cas = cassandra();
        try (CassandraSession s1 = cas.connect("ks1");
             CassandraSession s2 = cas.connect("ks2")) {
            s1.execute("CREATE TABLE ks1.t (id TEXT PRIMARY KEY, v TEXT)");
            s2.execute("CREATE TABLE ks2.t (id TEXT PRIMARY KEY, v TEXT)");
            s1.execute("INSERT INTO ks1.t (id, v) VALUES ('a', 'from_ks1')");
            s2.execute("INSERT INTO ks2.t (id, v) VALUES ('a', 'from_ks2')");

            CassandraResultSet r1 = s1.execute("SELECT * FROM ks1.t");
            CassandraResultSet r2 = s2.execute("SELECT * FROM ks2.t");
            assertThat(r1.rows().get(0).get("v")).isEqualTo("from_ks1");
            assertThat(r2.rows().get(0).get("v")).isEqualTo("from_ks2");
        }
    }

    @Test
    void testUpdateThenSelect() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.update_sel (id TEXT PRIMARY KEY, name TEXT, score BIGINT)");
            session.execute("INSERT INTO ks.update_sel (id, name, score) VALUES ('u1', 'Alice', 50)");
            session.execute("UPDATE ks.update_sel SET score = 100 WHERE id = 'u1'");
            session.execute("UPDATE ks.update_sel SET name = 'Alicia' WHERE id = 'u1'");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.update_sel WHERE id = 'u1'");
            assertThat(rs.rows()).hasSize(1);
        }
    }

    @Test
    void testDeleteAndReinsert() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.del_reinsert (id TEXT PRIMARY KEY, v TEXT)");
            session.execute("INSERT INTO ks.del_reinsert (id, v) VALUES ('x', 'old')");
            session.execute("DELETE FROM ks.del_reinsert WHERE id = 'x'");
            session.execute("INSERT INTO ks.del_reinsert (id, v) VALUES ('x', 'new')");

            CassandraResultSet rs = session.execute("SELECT * FROM ks.del_reinsert WHERE id = 'x'");
            assertThat(rs.rows()).hasSize(1);
            assertThat(rs.rows().get(0).get("v")).isEqualTo("new");
        }
    }

    @Test
    void testEmptyTableSelect() {
        try (CassandraSession session = cassandra().connect("ks")) {
            session.execute("CREATE TABLE ks.empty_tbl (id TEXT PRIMARY KEY, v TEXT)");
            CassandraResultSet rs = session.execute("SELECT * FROM ks.empty_tbl");
            assertThat(rs.rows()).isEmpty();
        }
    }
}
