package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * In-build SMOKE cell of the PEX + MDB + MDB-SQL interoperability suite.
 * <p>
 * Validates that the full pipeline works on every normal build:
 * <ol>
 *   <li>PEX parses SQL statements</li>
 *   <li>MDB-SQL routes them to the correct dialect engine</li>
 *   <li> MDB storage handles the physical data</li>
 *   <li> Results flow back through PEX result types</li>
 * </ol>
 * The full cell set (remaining round-trips, per-dialect SQL for all four
 * dialects, OLAP/mixed engine variants) lives in the opt-in
 * {@code mdb-sql-interop-tests} module — see {@code doc/ci-groups.md}
 * (run with {@code -PskipInteropTests=false}) and
 * {@code doc/COMPATIBILITY.md} for the interop matrix.
 */
class InteroperabilityTest {

    @TempDir
    Path tempDir;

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
}
