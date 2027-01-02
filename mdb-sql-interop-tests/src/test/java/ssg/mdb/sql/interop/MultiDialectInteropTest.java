package ssg.mdb.sql.interop;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
 * Interop cell: per-dialect SQL through the bridge — the same schema, DML,
 * aggregate and join statements executed against all four dialect engines
 * (PostgreSQL, MySQL, Oracle, MSSQL) backed by the same MDB storage.
 */
@Tag("interop-sql")
class MultiDialectInteropTest {

    @TempDir
    Path tempDir;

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

    @ParameterizedTest
    @EnumSource(value = DialectDatabase.DialectType.class, names = {"POSTGRESQL", "MYSQL", "ORACLE", "MSSQL"})
    void multiDialect_joinRoundTrip(DialectDatabase.DialectType dialect) {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", dialect)) {

            db.execute("CREATE TABLE departments (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(50))");
            db.execute("CREATE TABLE employees (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(50), dept_id INTEGER, salary INTEGER)");
            db.execute("INSERT INTO departments VALUES (1, 'Engineering'), (2, 'Sales')");
            db.execute("INSERT INTO employees VALUES (1, 'Alice', 1, 80000), (2, 'Bob', 1, 90000), (3, 'Charlie', 2, 70000)");

            Result<Object> r = db.execute(
                "SELECT d.name, e.name, e.salary " +
                "FROM employees e JOIN departments d ON e.dept_id = d.id");
            assertThat(r.isSuccess()).as("JOIN failed for dialect: %s", dialect).isTrue();

            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(3);
        }
    }
}
