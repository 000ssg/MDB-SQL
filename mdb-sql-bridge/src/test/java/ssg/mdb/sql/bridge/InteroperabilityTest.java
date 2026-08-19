package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;

/**
 * Cross-project interoperability tests — PEX + MDB + MDB-SQL integration.
 * <p>
 * Validates that the full pipeline works:
 * <ol>
 *   <li>PEX parses SQL statements</li>
 *   <li>MDB-SQL routes them to the correct dialect engine</li>
 *   <li> MDB storage handles the physical data</li>
 *   <li> Results flow back through PEX result types</li>
 * </ol>
 */
class InteroperabilityTest {

    @TempDir
    Path tempDir;

    // =========================================================================
    // Full pipeline: PEX parses → MDB-SQL executes → MDB stores
    // =========================================================================

    @Test
    void fullPipeline_createTableInsertSelect() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL)) {

            // DDL via PEX parser → MDB-SQL dialect → MDB storage
            db.execute("CREATE TABLE customers (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(100), balance DECIMAL(12,2))");

            // DML via PEX parser → MDB-SQL dialect → MDB storage
            db.execute("INSERT INTO customers (id, name, balance) VALUES (1, 'Alice', 1500.50)");
            db.execute("INSERT INTO customers (id, name, balance) VALUES (2, 'Bob', 2500.75)");
            db.execute("INSERT INTO customers (id, name, balance) VALUES (3, 'Charlie', 750.00)");

            // Query via PEX parser → MDB-SQL dialect → MDB storage → PEX result
            Result<Object> r = db.execute("SELECT id, name, balance FROM customers WHERE balance > 1000");
            assertThat(r.isSuccess()).isTrue();

            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(2);

            // Verify data integrity — names must be Alice and Bob
            var names = new java.util.HashSet<String>();
            for (var row : qr.rows()) {
                names.add((String) row.getValue(1));
            }
            assertThat(names).containsExactlyInAnyOrder("Alice", "Bob");
        }
    }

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

    // =========================================================================
    // Multi-dialect interoperability
    // =========================================================================

    @ParameterizedTest
    @EnumSource(value = DialectDatabase.DialectType.class, names = {"POSTGRESQL", "MYSQL", "ORACLE", "MSSQL"})
    void multiDialect_sameSchema_worksForAll(DialectDatabase.DialectType dialect) {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", dialect)) {

            db.execute("CREATE TABLE t (id INTEGER NOT NULL PRIMARY KEY, val VARCHAR(50))");
            db.execute("INSERT INTO t (id, val) VALUES (1, 'hello'), (2, 'world')");

            Result<Object> r = db.execute("SELECT id, val FROM t");
            assertThat(r.isSuccess()).as("Query failed for dialect: %s", dialect).isTrue();
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(2);
        }
    }

    @ParameterizedTest
    @EnumSource(value = DialectDatabase.DialectType.class, names = {"POSTGRESQL", "MYSQL", "ORACLE", "MSSQL"})
    void multiDialect_aggregateFunctions(DialectDatabase.DialectType dialect) {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", dialect)) {

            db.execute("CREATE TABLE scores (id INTEGER NOT NULL, subject VARCHAR(20), score INTEGER)");
            db.execute("INSERT INTO scores (id, subject, score) VALUES (1, 'math', 90)");
            db.execute("INSERT INTO scores (id, subject, score) VALUES (2, 'math', 80)");
            db.execute("INSERT INTO scores (id, subject, score) VALUES (3, 'science', 95)");

            Result<Object> r = db.execute("SELECT subject, AVG(score), SUM(score) FROM scores GROUP BY subject");
            assertThat(r.isSuccess()).as("Aggregate query failed for dialect: %s", dialect).isTrue();
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(2);
        }
    }

    // =========================================================================
    // PEX AST → MDB-SQL execution round-trip
    // =========================================================================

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

    // =========================================================================
    // OLAP + PEX interoperability
    // =========================================================================

    @Test
    void olapPipeline_windowFunctions() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (OlapMdbDatabase db = DialectEngineFactory.olap(
                fs, ds, null, tempDir, "olap_ns")) {

            db.execute("CREATE TABLE sales (region VARCHAR(20), product VARCHAR(20), amount INTEGER)");
            db.execute("INSERT INTO sales VALUES ('West', 'A', 100), ('West', 'B', 200)");
            db.execute("INSERT INTO sales VALUES ('East', 'A', 150), ('East', 'B', 250)");

            Result<Object> r = db.execute(
                "SELECT region, product, amount, " +
                "  SUM(amount) OVER (PARTITION BY region) AS region_total " +
                "FROM sales");
            assertThat(r.isSuccess()).isTrue();
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(4);
        }
    }

    @Test
    void olapPipeline_cteGroupBy() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (OlapMdbDatabase db = DialectEngineFactory.olap(
                fs, ds, null, tempDir, "olap_ns")) {

            db.execute("CREATE TABLE orders (year INTEGER, region VARCHAR(20), revenue INTEGER)");
            db.execute("INSERT INTO orders VALUES (2024, 'West', 1000), (2024, 'East', 2000)");
            db.execute("INSERT INTO orders VALUES (2025, 'West', 1500), (2025, 'East', 2500)");

            // CTE with GROUP BY (CTE support confirmed in OLAP demos)
            Result<Object> r = db.execute(
                "WITH yearly AS (SELECT year, SUM(revenue) AS total FROM orders GROUP BY year) " +
                "SELECT year, total FROM yearly");
            assertThat(r.isSuccess()).isTrue();
            QueryResult qr = (QueryResult) r.value();
            // Both years present
            assertThat(qr.rows()).hasSize(2);
        }
    }

    // =========================================================================
    // Mixed mode: OLTP + OLAP sharing the same MDB storage
    // =========================================================================

    @Test
    void mixedMode_sharesStorage() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbEngineSet engines = DialectEngineFactory.mixed(
                fs, ds, null, tempDir,
                "oltp_ns", "olap_ns", "stream_ns",
                DialectDatabase.DialectType.POSTGRESQL)) {

            // OLTP writes
            engines.oltp().execute("CREATE TABLE oltp_table (id INTEGER NOT NULL, val INTEGER)");
            engines.oltp().execute("INSERT INTO oltp_table VALUES (1, 100), (2, 200)");

            // OLAP writes
            engines.olap().execute("CREATE TABLE olap_table (id INTEGER NOT NULL, amount INTEGER)");
            engines.olap().execute("INSERT INTO olap_table VALUES (1, 100), (2, 200)");

            // Both engines can query
            Result<Object> r1 = engines.oltp().execute("SELECT COUNT(*) FROM oltp_table");
            assertThat(r1.isSuccess()).isTrue();
            QueryResult qr1 = (QueryResult) r1.value();
            assertThat(((Number) qr1.rows().get(0).getValue(0)).longValue()).isEqualTo(2L);

            Result<Object> r2 = engines.olap().execute("SELECT SUM(amount) FROM olap_table");
            assertThat(r2.isSuccess()).isTrue();
            QueryResult qr2 = (QueryResult) r2.value();
            assertThat(((Number) qr2.rows().get(0).getValue(0)).longValue()).isEqualTo(300L);
        }
    }
}
