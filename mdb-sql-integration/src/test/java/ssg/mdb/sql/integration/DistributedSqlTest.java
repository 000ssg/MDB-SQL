package ssg.mdb.sql.integration;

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
import ssg.mdb.sql.bridge.DistributedSqlNode;
import ssg.mdb.sql.server.BlockingTransport;
import ssg.mdb.sql.server.MdbSqlServer;
import ssg.mdb.sql.server.MdbSqlServerConfig;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for distributed MDB-SQL.
 *
 * <p>Each test starts a 1-master + 1-remote cluster using {@link DistributedConfig}
 * and full {@link MdbSqlServer} instances. Tests verify:
 * <ul>
 *   <li>Master can execute DDL+DML and SELECT independently</li>
 *   <li>Remote INSERT is pushed to master synchronously at commit time</li>
 *   <li>Both nodes serve full dialect SQL (GROUP BY, aggregates)</li>
 *   <li>VACUUM on remote returns an error (UnsupportedOperationException)</li>
 *   <li>Node role is reported correctly from {@link DistributedSqlNode#role()}</li>
 * </ul>
 *
 * <h3>Schema sharing note</h3>
 * Both master and remote nodes use the <em>same</em> {@link FileTableDescriptorStore}
 * directory ({@code schemaDir}). This mirrors a real deployment where the schema
 * registry is shared (e.g., a volume mount or a replicated store). DDL issued on
 * the master is therefore immediately visible to the remote's descriptor store.
 *
 * <h3>Read propagation note</h3>
 * In OPTIMISTIC_DELTA mode, a remote INSERT is pushed to master synchronously at
 * commit. Master SELECT sees the data immediately. Remote reads come from the
 * remote's own local {@link ssg.mdb.distributed.core.RemoteFragmentStore} (backed
 * by {@code remoteDir}); the remote receives a CMD_SYNC_NOTIFY from master after a
 * peer commit, but this is asynchronous. Therefore only remote→master propagation
 * is tested deterministically.
 *
 * <h3>Port allocation note</h3>
 * All three cluster ports (master data {@code P}, coordination {@code P+1},
 * remote data {@code R}) are chosen while all three are simultaneously bound,
 * and the remote data socket stays open until the remote transport adopts it
 * (see {@link #acquireClusterPorts()}). Windows recycles just-freed ephemeral
 * ports to the next port-0 socket, so a probe-then-bind sequence left a window
 * in which the remote's {@code MasterChannel} client socket — opened inside
 * {@link ssg.mdb.sql.bridge.DistributedSqlNode#start} before the data bind —
 * could take {@code R}, making the data bind fail with a {@code BindException}
 * on every test run.
 */
class DistributedSqlTest {

    @TempDir
    Path masterDir;

    @TempDir
    Path remoteDir;

    @TempDir
    Path schemaDir;   // shared schema dir for both nodes

    private MdbSqlServer masterServer;
    private MdbSqlServer remoteServer;

    private int masterPort;
    private int remotePort;

    /**
     * The three cluster ports: master data port {@code P}, coordination port
     * {@code P+1}, remote data port {@code R} — plus the remote's data socket,
     * still open.
     *
     * <p>{@code remoteHeldSocket} must be handed to the remote transport's
     * {@link BlockingTransport#BlockingTransport(ServerSocketChannel)}
     * constructor: it stays bound through remote startup so the port-0 client
     * socket opened by {@code MasterChannel} cannot be assigned {@code R}.
     */
    private record ClusterPorts(int masterPort, int remotePort, ServerSocketChannel remoteHeldSocket) {
    }

    /**
     * Choose all three cluster ports while every one of them is bound.
     *
     * <p>{@code R} is assigned while {@code P} and {@code P+1} are bound, so
     * {@code R ∉ {P, P+1}}. The probe sockets for {@code P}/{@code P+1} are
     * closed as soon as {@code R} is secured — safe, because the master's
     * startup path performs only exact-port binds (no port-0 allocations)
     * between the probe closing and the master's real binds.
     *
     * <p>The remote data socket is <em>not</em> closed: it is returned open
     * for the remote transport to adopt.
     */
    private static ClusterPorts acquireClusterPorts() throws IOException {
        for (int attempt = 0; attempt < 30; attempt++) {
            ServerSocket dataProbe = new ServerSocket(0);
            ServerSocket coordProbe = null;
            ServerSocketChannel remoteHeld = null;
            boolean secured = false;
            try {
                int master = dataProbe.getLocalPort();
                coordProbe = new ServerSocket(master + 1);
                remoteHeld = ServerSocketChannel.open();
                remoteHeld.configureBlocking(true);
                remoteHeld.socket().setReuseAddress(true);
                remoteHeld.bind(new InetSocketAddress("localhost", 0));
                secured = true; // from here on, remoteHeld is the caller's to adopt
                return new ClusterPorts(master,
                        ((InetSocketAddress) remoteHeld.getLocalAddress()).getPort(),
                        remoteHeld);
            } catch (IOException ignored) {
                // P+1 in use (or channel setup failed) — retry with a fresh triple
            } finally {
                if (!secured) {
                    closeQuietly(remoteHeld);
                }
                closeQuietly(coordProbe);
                closeQuietly(dataProbe);
            }
        }
        throw new IOException("Could not find free cluster ports after 30 attempts");
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    @BeforeEach
    void startCluster() throws Exception {
        // All three ports are chosen while simultaneously bound (see
        // acquireClusterPorts); the remote data socket stays open until the
        // remote transport adopts it.
        ClusterPorts ports = acquireClusterPorts();
        masterPort = ports.masterPort();
        remotePort = ports.remotePort();

        // Both nodes share the same descriptor store so DDL propagates via the shared schema dir
        TableDescriptorStore sharedDs = new FileTableDescriptorStore(schemaDir);

        NodeDescriptor masterDesc = new NodeDescriptor(
                "master", "localhost", masterPort, NodeRole.MASTER, NodeStatus.STARTING);
        NodeDescriptor remoteDesc = new NodeDescriptor(
                "remote-0", "localhost", remotePort, NodeRole.REMOTE, NodeStatus.STARTING);
        List<NodeDescriptor> allNodes = List.of(masterDesc, remoteDesc);

        DistributedConfig masterCfg = DistributedConfig.of(masterDesc, allNodes);
        DistributedConfig remoteCfg = DistributedConfig.of(remoteDesc, allNodes);

        MdbSqlServerConfig masterSrvCfg = MdbSqlServerConfig.builder()
                .host("localhost")
                .port(masterPort)
                .descriptorStore(sharedDs)
                .basePath(masterDir)
                .defaultNamespace("public")
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .clusterConfig(masterCfg)
                .build();

        // Start master first so RemoteNodeAcceptor is listening on masterPort+1.
        // The coordination port is bound synchronously inside start()
        // (RemoteNodeAcceptor binds before returning) — no readiness wait needed.
        masterServer = MdbSqlServer.start(masterSrvCfg,
                new BlockingTransport("localhost", masterPort));

        MdbSqlServerConfig remoteSrvCfg = MdbSqlServerConfig.builder()
                .host("localhost")
                .port(remotePort)
                .descriptorStore(sharedDs)
                .basePath(remoteDir)
                .defaultNamespace("public")
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .clusterConfig(remoteCfg)
                .build();

        // The remote transport adopts the still-bound data socket — R was
        // secured in acquireClusterPorts and must not be re-allocated.
        remoteServer = MdbSqlServer.start(remoteSrvCfg,
                new BlockingTransport(ports.remoteHeldSocket()));
    }

    @AfterEach
    void stopCluster() {
        if (remoteServer != null) remoteServer.close();
        if (masterServer != null) masterServer.close();
    }

    // -----------------------------------------------------------------------
    // Test 1: Master can CREATE TABLE, INSERT, and SELECT
    // -----------------------------------------------------------------------
    @Test
    void testMasterCanExecuteSelectOnCreatedTable() throws Exception {
        try (MinimalPgClient client = new MinimalPgClient("localhost", masterServer.port())) {
            client.connect();
            client.query("CREATE TABLE master_only (id INTEGER, name VARCHAR)");
            client.query("INSERT INTO master_only VALUES (1, 'hello')");
            MinimalPgClient.QueryResult result = client.query("SELECT id, name FROM master_only");
            assertThat(result.rows()).hasSize(1);
            assertThat(result.rows().get(0)).containsExactly("1", "hello");
        }
    }

    // -----------------------------------------------------------------------
    // Test 2: Remote INSERT is immediately visible on master (delta push)
    // -----------------------------------------------------------------------
    @Test
    void testRemoteCanInsertAndMasterSeesIt() throws Exception {
        // Create the table on master (writes schema to shared schemaDir)
        try (MinimalPgClient masterClient = new MinimalPgClient("localhost", masterServer.port())) {
            masterClient.connect();
            masterClient.query("CREATE TABLE shared_data (id INTEGER, value VARCHAR)");
        }

        // Insert on remote — schema is visible via shared schemaDir;
        // delta is pushed to master synchronously at commit
        try (MinimalPgClient remoteClient = new MinimalPgClient("localhost", remoteServer.port())) {
            remoteClient.connect();
            remoteClient.query("INSERT INTO shared_data VALUES (42, 'from-remote')");
        }

        // Master should see the inserted row
        try (MinimalPgClient masterClient = new MinimalPgClient("localhost", masterServer.port())) {
            masterClient.connect();
            long deadline = System.currentTimeMillis() + 500;
            List<List<String>> rows = List.of();
            while (System.currentTimeMillis() < deadline) {
                MinimalPgClient.QueryResult r = masterClient.query(
                        "SELECT id, value FROM shared_data WHERE id = 42");
                rows = r.rows();
                if (!rows.isEmpty()) break;
                Thread.sleep(50);
            }
            assertThat(rows)
                    .as("Row inserted on remote should propagate to master within 500ms")
                    .hasSize(1);
            assertThat(rows.get(0)).containsExactly("42", "from-remote");
        }
    }

    // -----------------------------------------------------------------------
    // Test 3: Master INSERT is visible on master (baseline correctness)
    // -----------------------------------------------------------------------
    @Test
    void testMasterInsertIsVisibleOnMaster() throws Exception {
        try (MinimalPgClient client = new MinimalPgClient("localhost", masterServer.port())) {
            client.connect();
            client.query("CREATE TABLE inventory (sku VARCHAR, qty INTEGER)");
            client.query("INSERT INTO inventory VALUES ('ITEM-001', 100)");
            client.query("INSERT INTO inventory VALUES ('ITEM-002', 50)");
            MinimalPgClient.QueryResult result = client.query(
                    "SELECT sku, qty FROM inventory ORDER BY sku");
            assertThat(result.rows()).hasSize(2);
            assertThat(result.rows().get(0).get(0)).isEqualTo("ITEM-001");
            assertThat(result.rows().get(1).get(0)).isEqualTo("ITEM-002");
        }
    }

    // -----------------------------------------------------------------------
    // Test 4: Both nodes serve GROUP BY aggregate SQL
    // -----------------------------------------------------------------------
    @Test
    void testBothNodesServeFullDialectSql() throws Exception {
        // GROUP BY on master
        try (MinimalPgClient client = new MinimalPgClient("localhost", masterServer.port())) {
            client.connect();
            client.query("CREATE TABLE sales (region VARCHAR, amount INTEGER)");
            client.query("INSERT INTO sales VALUES ('east', 10)");
            client.query("INSERT INTO sales VALUES ('east', 20)");
            client.query("INSERT INTO sales VALUES ('west', 15)");

            MinimalPgClient.QueryResult result = client.query(
                    "SELECT region, SUM(amount) FROM sales GROUP BY region ORDER BY region");
            assertThat(result.rows()).hasSize(2);
            assertThat(result.rows().get(0).get(0)).isEqualTo("east");
            assertThat(result.rows().get(1).get(0)).isEqualTo("west");
        }

        // GROUP BY on remote (its own local data)
        try (MinimalPgClient client = new MinimalPgClient("localhost", remoteServer.port())) {
            client.connect();
            client.query("CREATE TABLE local_agg (cat VARCHAR, val INTEGER)");
            client.query("INSERT INTO local_agg VALUES ('A', 5)");
            client.query("INSERT INTO local_agg VALUES ('A', 5)");
            client.query("INSERT INTO local_agg VALUES ('B', 3)");

            MinimalPgClient.QueryResult result = client.query(
                    "SELECT cat, COUNT(*) FROM local_agg GROUP BY cat ORDER BY cat");
            assertThat(result.rows()).hasSize(2);
            assertThat(result.rows().get(0).get(0)).isEqualTo("A");
            assertThat(result.rows().get(1).get(0)).isEqualTo("B");
        }
    }

    // -----------------------------------------------------------------------
    // Test 5: VACUUM on remote returns an error
    // -----------------------------------------------------------------------
    @Test
    void testRemoteVacuumThrowsError() throws Exception {
        try (MinimalPgClient client = new MinimalPgClient("localhost", remoteServer.port())) {
            client.connect();
            client.query("CREATE TABLE vac_test (id INTEGER)");
            // VACUUM is not supported on remote nodes (RemoteFragmentStore.vacuum()
            // throws UnsupportedOperationException)
            assertThatThrownBy(() -> client.query("VACUUM"))
                    .isInstanceOf(IOException.class);
        }
    }

    // -----------------------------------------------------------------------
    // Test 6: Multiple remote INSERTs all reach master
    // -----------------------------------------------------------------------
    @Test
    void testMultipleRemoteInsertsReachMaster() throws Exception {
        try (MinimalPgClient masterClient = new MinimalPgClient("localhost", masterServer.port())) {
            masterClient.connect();
            masterClient.query("CREATE TABLE bulk_data (n INTEGER)");
        }

        try (MinimalPgClient remoteClient = new MinimalPgClient("localhost", remoteServer.port())) {
            remoteClient.connect();
            for (int i = 1; i <= 5; i++) {
                remoteClient.query("INSERT INTO bulk_data VALUES (" + i + ")");
            }
        }

        try (MinimalPgClient masterClient = new MinimalPgClient("localhost", masterServer.port())) {
            masterClient.connect();
            long deadline = System.currentTimeMillis() + 500;
            int count = 0;
            while (System.currentTimeMillis() < deadline) {
                MinimalPgClient.QueryResult r = masterClient.query(
                        "SELECT COUNT(*) FROM bulk_data");
                if (!r.rows().isEmpty()) {
                    String countStr = r.rows().get(0).get(0);
                    try { count = Integer.parseInt(countStr); } catch (NumberFormatException ignored) {}
                }
                if (count >= 5) break;
                Thread.sleep(50);
            }
            assertThat(count)
                    .as("All 5 rows inserted on remote should propagate to master within 500ms")
                    .isEqualTo(5);
        }
    }

    // -----------------------------------------------------------------------
    // Test 7: Node roles are reported correctly
    // -----------------------------------------------------------------------
    @Test
    void testMasterAndRemoteRolesReportedCorrectly() {
        assertThat(masterServer.distributedNode())
                .as("master server should have a distributed node")
                .isNotNull();
        assertThat(masterServer.distributedNode().role())
                .isEqualTo(NodeRole.MASTER);

        assertThat(remoteServer.distributedNode())
                .as("remote server should have a distributed node")
                .isNotNull();
        assertThat(remoteServer.distributedNode().role())
                .isEqualTo(NodeRole.REMOTE);
    }
}
