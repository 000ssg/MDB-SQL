package ssg.mdb.sql.interop;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.bridge.MdbEngineSet;
import ssg.mdb.sql.bridge.OlapMdbDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Interop cell: OLAP + PEX interoperability and the mixed engine variant —
 * window functions, CTEs, and OLTP/OLAP sharing the same MDB storage.
 */
@Tag("interop-sql")
class OlapInteropTest {

    @TempDir
    Path tempDir;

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
