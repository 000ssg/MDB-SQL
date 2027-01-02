package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.distributed.api.DistributedConfig;
import ssg.mdb.distributed.api.NodeDescriptor;
import ssg.mdb.distributed.api.NodeRole;
import ssg.mdb.distributed.api.NodeStatus;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.bridge.DialectEngineFactory.DistributedEngineResult;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.Row;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * In-module tests for the distributed engine path:
 * {@link DialectEngineFactory#distributed} / {@link DistributedSqlNode} with a
 * 1-master + 1-remote cluster on ephemeral ports. The end-to-end equivalent
 * over the PG wire lives in {@code mdb-sql-integration}
 * ({@code DistributedSqlTest}); these tests measure the same classes in-module.
 *
 * <p>Both nodes share one {@link FileTableDescriptorStore} directory — a
 * shared schema registry, as in a real deployment (volume mount). DDL issued
 * on the master is therefore visible to the remote's descriptor store.
 */
class DistributedSqlNodeTest {

    @TempDir
    Path masterDir;
    @TempDir
    Path remoteDir;
    @TempDir
    Path schemaDir;

    private int masterPort;
    private int remotePort;
    private TableDescriptorStore sharedDescriptors;
    private DistributedEngineResult master;
    private DistributedEngineResult remote;

    @BeforeEach
    void startCluster() throws Exception {
        masterPort = findFreePortPair();
        remotePort = findFreePort();

        sharedDescriptors = new FileTableDescriptorStore(schemaDir);
        NodeDescriptor masterDesc = new NodeDescriptor(
                "master", "localhost", masterPort, NodeRole.MASTER, NodeStatus.STARTING);
        NodeDescriptor remoteDesc = new NodeDescriptor(
                "remote-0", "localhost", remotePort, NodeRole.REMOTE, NodeStatus.STARTING);
        List<NodeDescriptor> allNodes = List.of(masterDesc, remoteDesc);

        // Master first: RemoteNodeAcceptor binds synchronously inside start(),
        // so the remote's MasterChannel can connect right after.
        master = DialectEngineFactory.distributed(
                DistributedConfig.of(masterDesc, allNodes), masterDir, sharedDescriptors,
                "public", DialectDatabase.DialectType.POSTGRESQL);
        remote = DialectEngineFactory.distributed(
                DistributedConfig.of(remoteDesc, allNodes), remoteDir, sharedDescriptors,
                "public", DialectDatabase.DialectType.POSTGRESQL);
    }

    @AfterEach
    void closeCluster() {
        closeQuietly(remote);
        closeQuietly(master);
    }

    private static void closeQuietly(DistributedEngineResult result) {
        if (result != null) {
            try { result.close(); } catch (Exception ignored) {}
        }
    }

    /** Free port P with P+1 also free (the coordination port is localNode().port() + 1). */
    private static int findFreePortPair() throws IOException {
        for (int attempt = 0; attempt < 30; attempt++) {
            try (ServerSocket s1 = new ServerSocket(0)) {
                int p = s1.getLocalPort();
                try (ServerSocket s2 = new ServerSocket(p + 1)) {
                    return p;
                } catch (IOException ignored) {
                    // p+1 in use, retry
                }
            }
        }
        throw new IOException("Could not find two consecutive free ports after 30 attempts");
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    // ------------------------------------------------------------------
    // Node construction / roles
    // ------------------------------------------------------------------

    @Test
    void factoryDistributed_reportsRolesAndComponents() {
        assertThat(master.node().role()).isEqualTo(NodeRole.MASTER);
        assertThat(master.node().masterCoordinator()).isNotNull();
        assertThat(master.node().masterChannel()).isNull();

        assertThat(remote.node().role()).isEqualTo(NodeRole.REMOTE);
        assertThat(remote.node().masterChannel()).isNotNull();
        assertThat(remote.node().masterCoordinator()).isNull();

        // Both nodes expose the store + tx manager the factory built for them
        assertThat(master.node().fragmentStore()).isNotNull();
        assertThat(master.node().txManager()).isNotNull();
        assertThat(remote.node().fragmentStore()).isNotNull();
        assertThat(remote.node().txManager()).isNotNull();
    }

    // ------------------------------------------------------------------
    // Master-only SQL
    // ------------------------------------------------------------------

    @Test
    void master_ddlDmlSelect_roundTrip() {
        mustSucceed(master.db().execute("CREATE TABLE t (id INT, name TEXT)"));
        mustSucceed(master.db().execute("INSERT INTO t VALUES (1, 'alpha')"));
        mustSucceed(master.db().execute("INSERT INTO t VALUES (2, 'beta')"));

        Result<Object> result = master.db().execute("SELECT id, name FROM t ORDER BY id");
        mustSucceed(result);
        QueryResult qr = (QueryResult) result.value();
        assertThat(qr.rows()).hasSize(2);
        assertThat(qr.rows().get(0).getValue(0)).asString().isEqualTo("1");
        assertThat(qr.rows().get(0).getValue(1)).asString().isEqualTo("alpha");
        assertThat(qr.rows().get(1).getValue(1)).asString().isEqualTo("beta");
    }

    // ------------------------------------------------------------------
    // Remote -> master delta propagation
    // ------------------------------------------------------------------

    @Test
    void remoteInsert_propagatesToMasterAtCommit() throws Exception {
        mustSucceed(master.db().execute("CREATE TABLE shared (id INT, value TEXT)"));

        mustSucceed(remote.db().execute("INSERT INTO shared VALUES (42, 'from-remote')"));

        List<Row> rows = pollMasterForRows("SELECT value FROM shared WHERE id = 42", 1);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getValue(0)).asString().isEqualTo("from-remote");
    }

    @Test
    void masterUpdate_updatesRowInPlace() {
        // Update on the node that owns the row: the delta path is the same
        // RowStore updateRow (mirrored to MDB). Remote-side updates of
        // master-owned rows are not deterministic (remote reads come from its
        // own local store — see DistributedSqlTest in mdb-sql-integration).
        mustSucceed(master.db().execute("CREATE TABLE upd (id INT, n INT)"));
        mustSucceed(master.db().execute("INSERT INTO upd VALUES (1, 10)"));
        mustSucceed(master.db().execute("INSERT INTO upd VALUES (2, 20)"));

        mustSucceed(master.db().execute("UPDATE upd SET n = 99 WHERE id = 1"));

        Result<Object> result = master.db().execute("SELECT n FROM upd WHERE id = 1");
        mustSucceed(result);
        List<Row> rows = ((QueryResult) result.value()).rows();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getValue(0)).asString().isEqualTo("99");
    }

    @Test
    void multipleRemoteInserts_allReachMaster() throws Exception {
        mustSucceed(master.db().execute("CREATE TABLE bulk (n INT)"));

        for (int i = 1; i <= 5; i++) {
            mustSucceed(remote.db().execute("INSERT INTO bulk VALUES (" + i + ")"));
        }

        List<Row> rows = pollMasterForRows("SELECT n FROM bulk", 5);
        assertThat(rows).hasSize(5);
    }

    // ------------------------------------------------------------------
    // Remote limitations
    // ------------------------------------------------------------------

    @Test
    void remoteVacuum_reportsError() {
        mustSucceed(remote.db().execute("CREATE TABLE vac (id INT)"));

        // RemoteFragmentStore.vacuum() is unsupported — the statement must
        // fail (either as a failed Result or the raw exception, depending on
        // where the executor catches it); it must never silently succeed.
        try {
            Result<Object> result = remote.db().execute("VACUUM");
            assertThat(result.isSuccess())
                    .as("VACUUM must not succeed on a remote node").isFalse();
        } catch (UnsupportedOperationException e) {
            // expected: the store rejects VACUUM
        }
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Test
    void close_tearsDownDatabaseAndNode() {
        assertThatCode(master::close).doesNotThrowAnyException();
        assertThatCode(remote::close).doesNotThrowAnyException();
        // @AfterEach closes both again; closeQuietly absorbs any non-idempotency
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void mustSucceed(Result<Object> result) {
        assertThat(result.isSuccess())
                .as(() -> result.isSuccess() ? "" : result.error().message())
                .isTrue();
    }

    /**
     * Polls a master-side SELECT until the expected number of rows arrives.
     * Each poll uses a FRESH master engine: {@link MdbBackedSchema} caches the
     * {@link TrackingTable} per engine instance, so an engine created before the
     * remote insert would keep reading its stale (empty) table. This mirrors
     * the wire flow, where every client connection gets its own session engine.
     * (Delta materialization on the master can also lag the push slightly.)
     */
    private List<Row> pollMasterForRows(String sql, int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        List<Row> rows = List.of();
        while (System.currentTimeMillis() < deadline) {
            MdbDialectDatabase fresh = DialectEngineFactory.oltp(
                    master.node().fragmentStore(), sharedDescriptors,
                    master.node().txManager(), masterDir, "public",
                    DialectDatabase.DialectType.POSTGRESQL);
            try {
                Result<Object> result = fresh.execute(sql);
                if (result.isSuccess() && result.value() instanceof QueryResult qr) {
                    rows = qr.rows();
                    if (rows.size() >= expected) return rows;
                }
            } finally {
                fresh.close();
            }
            Thread.sleep(50);
        }
        return rows;
    }
}
