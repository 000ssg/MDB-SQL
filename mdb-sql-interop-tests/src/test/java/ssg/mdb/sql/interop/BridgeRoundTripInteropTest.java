package ssg.mdb.sql.interop;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Interop cell: bridge round-trip — PEX parses SQL statements, MDB-SQL
 * routes them to the correct dialect engine, MDB storage handles the
 * physical data, and results flow back through PEX result types.
 * <p>
 * The full pipeline smoke test (create/insert/select) stays in the normal
 * build as {@code mdb-sql-bridge}'s {@code InteroperabilityTest}; this cell
 * carries the remaining round-trip coverage and runs opt-in
 * ({@code -PskipInteropTests=false}).
 */
@Tag("interop-sql")
class BridgeRoundTripInteropTest {

    @TempDir
    Path tempDir;

    @Test
    void fullPipeline_updateDelete() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL)) {

            db.execute("CREATE TABLE items (id INTEGER NOT NULL, qty INTEGER)");
            db.execute("INSERT INTO items (id, qty) VALUES (1, 100)");
            db.execute("INSERT INTO items (id, qty) VALUES (2, 200)");

            // UPDATE
            Result<Object> u = db.execute("UPDATE items SET qty = qty + 50 WHERE id = 1");
            assertThat(u.isSuccess()).isTrue();

            // Verify update
            Result<Object> r = db.execute("SELECT qty FROM items WHERE id = 1");
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(1);
            assertThat(qr.rows().get(0).getValue(0)).isEqualTo(150L);

            // DELETE
            Result<Object> d = db.execute("DELETE FROM items WHERE id = 2");
            assertThat(d.isSuccess()).isTrue();

            // Verify delete
            r = db.execute("SELECT COUNT(*) FROM items");
            qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(1);
            assertThat(((Number) qr.rows().get(0).getValue(0)).longValue()).isEqualTo(1L);
        }
    }

    @Test
    void astRoundTrip_join() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL)) {

            db.execute("CREATE TABLE departments (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(50))");
            db.execute("CREATE TABLE employees (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(50), dept_id INTEGER, salary INTEGER)");
            db.execute("INSERT INTO departments VALUES (1, 'Engineering'), (2, 'Sales')");
            db.execute("INSERT INTO employees VALUES (1, 'Alice', 1, 80000), (2, 'Bob', 1, 90000), (3, 'Charlie', 2, 70000)");

            // JOIN query
            Result<Object> r = db.execute(
                "SELECT d.name, e.name, e.salary " +
                "FROM employees e JOIN departments d ON e.dept_id = d.id");
            assertThat(r.isSuccess()).isTrue();

            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(3);

            // Verify all employees have departments
            var deptNames = new java.util.HashSet<String>();
            for (var row : qr.rows()) {
                deptNames.add((String) row.getValue(0));
            }
            assertThat(deptNames).containsExactlyInAnyOrder("Engineering", "Sales");
        }
    }

    @Test
    void astRoundTrip_countWithWhere() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL)) {

            db.execute("CREATE TABLE products (id INTEGER NOT NULL, name VARCHAR(50), price INTEGER)");
            db.execute("INSERT INTO products VALUES (1, 'Widget', 100)");
            db.execute("INSERT INTO products VALUES (2, 'Gadget', 200)");
            db.execute("INSERT INTO products VALUES (3, 'Thing', 50)");

            // Simple filter
            Result<Object> r = db.execute("SELECT COUNT(*) FROM products WHERE price >= 100");
            assertThat(r.isSuccess()).isTrue();
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(1);
            assertThat(((Number) qr.rows().get(0).getValue(0)).longValue()).isEqualTo(2L);
        }
    }
}
