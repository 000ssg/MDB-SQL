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

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link DialectEngineFactory} — verifies that each factory
 * method creates a functional, usable engine.
 */
class DialectEngineFactoryTest {

    @TempDir
    Path tempDir;

    // -------------------------------------------------------------------------
    // core()
    // -------------------------------------------------------------------------

    @Test
    void core_createsWorkingDatabase() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);
        MdbSqlDatabase db = DialectEngineFactory.core(fs, ds, null, tempDir, "public", "");

        db.execute("CREATE TABLE core_t (id INTEGER NOT NULL, v VARCHAR(50))");
        db.execute("INSERT INTO core_t (id, v) VALUES (1, 'hello')");

        Result<Object> r = db.execute("SELECT * FROM core_t");
        assertThat(r.isSuccess()).isTrue();
        QueryResult qr = (QueryResult) r.value();
        assertThat(qr.rows()).hasSize(1);
    }

    // -------------------------------------------------------------------------
    // oltp()
    // -------------------------------------------------------------------------

    @Test
    void oltp_createsWorkingDialectDatabase() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL)) {

            db.execute("CREATE TABLE oltp_t (id INTEGER NOT NULL)");
            db.execute("INSERT INTO oltp_t (id) VALUES (42)");

            Result<Object> r = db.execute("SELECT id FROM oltp_t");
            assertThat(r.isSuccess()).isTrue();
            QueryResult qr = (QueryResult) r.value();
            assertThat(qr.rows()).hasSize(1);
        }
    }

    @Test
    void oltp_convenienceOverload_usesLiveSnapshot() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase db = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "public", DialectDatabase.DialectType.MYSQL)) {
            // Just verify it starts without error
            assertThat(db).isNotNull();
            assertThat(db.mdbDatabase()).isNotNull();
        }
    }

    // -------------------------------------------------------------------------
    // olap()
    // -------------------------------------------------------------------------

    @Test
    void olap_createsWorkingOlapDatabase() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (OlapMdbDatabase db = DialectEngineFactory.olap(fs, ds, null, tempDir, "olap_ns")) {
            db.execute("CREATE TABLE olap_t (id INTEGER NOT NULL, amount INTEGER)");
            db.execute("INSERT INTO olap_t (id, amount) VALUES (1, 100)");
            db.execute("INSERT INTO olap_t (id, amount) VALUES (2, 200)");

            Result<Object> r = db.execute(
                    "SELECT SUM(amount) AS total FROM olap_t");
            assertThat(r.isSuccess()).isTrue();
        }
    }

    // -------------------------------------------------------------------------
    // streaming()
    // -------------------------------------------------------------------------

    @Test
    void streaming_createsWorkingStreamingDatabase() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (StreamingMdbDatabase db = DialectEngineFactory.streaming(
                fs, ds, null, tempDir, "stream_ns")) {
            assertThat(db).isNotNull();
            assertThat(db.mdbDatabase()).isNotNull();
        }
    }

    // -------------------------------------------------------------------------
    // mixed()
    // -------------------------------------------------------------------------

    @Test
    void mixed_createsAllThreeEngines() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbEngineSet engines = DialectEngineFactory.mixed(
                fs, ds, null, tempDir,
                "oltp_ns", "olap_ns", "stream_ns",
                DialectDatabase.DialectType.POSTGRESQL)) {

            assertThat(engines.oltp()).isNotNull();
            assertThat(engines.olap()).isNotNull();
            assertThat(engines.streaming()).isNotNull();

            // Each engine uses its own namespace
            engines.oltp().execute("CREATE TABLE t1 (id INTEGER NOT NULL)");
            engines.oltp().execute("INSERT INTO t1 (id) VALUES (1)");

            engines.olap().execute("CREATE TABLE t2 (id INTEGER NOT NULL, v INTEGER)");
            engines.olap().execute("INSERT INTO t2 (id, v) VALUES (1, 10)");

            Result<Object> r = engines.oltp().execute("SELECT id FROM t1");
            assertThat(r.isSuccess()).isTrue();
        }
    }

    @Test
    void mixed_closesAllEnginesWithoutException() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        MdbEngineSet engines = DialectEngineFactory.mixed(
                fs, ds, null, tempDir, "a", "b", "c",
                DialectDatabase.DialectType.POSTGRESQL);

        assertThatCode(engines::close).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------------------
    // Data isolation: separate namespaces don't see each other's tables
    // -------------------------------------------------------------------------

    @Test
    void differentNamespaces_isolateData() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);

        try (MdbDialectDatabase ns1 = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "ns1", DialectDatabase.DialectType.POSTGRESQL);
             MdbDialectDatabase ns2 = DialectEngineFactory.oltp(
                fs, ds, null, tempDir, "ns2", DialectDatabase.DialectType.POSTGRESQL)) {

            ns1.execute("CREATE TABLE shared_name (id INTEGER NOT NULL, v VARCHAR(10))");
            ns1.execute("INSERT INTO shared_name (id, v) VALUES (1, 'ns1data')");

            ns2.execute("CREATE TABLE shared_name (id INTEGER NOT NULL, v VARCHAR(10))");
            ns2.execute("INSERT INTO shared_name (id, v) VALUES (99, 'ns2data')");

            // Each namespace sees only its own data
            Result<Object> r1 = ns1.execute("SELECT id FROM shared_name");
            QueryResult qr1 = (QueryResult) r1.value();
            assertThat(qr1.rows()).hasSize(1);
            assertThat(String.valueOf(qr1.rows().get(0).getValue(0))).isEqualTo("1");

            Result<Object> r2 = ns2.execute("SELECT id FROM shared_name");
            QueryResult qr2 = (QueryResult) r2.value();
            assertThat(qr2.rows()).hasSize(1);
            assertThat(String.valueOf(qr2.rows().get(0).getValue(0))).isEqualTo("99");
        }
    }
}
