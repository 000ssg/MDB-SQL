package ssg.mdb.sql.bridge;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.distributed.api.ClusterConfig;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.core.ColumnStoreRowStore;
import ssg.mdb.sql.core.MdbSchemaEditor;
import ssg.mdb.sql.core.MdbSchemaView;
import ssg.mdb.tx.TransactionManager;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Factory for creating the various flavours of MDB-backed SQL engines.
 *
 * <h3>Usage pattern</h3>
 * <pre>{@code
 * // Obtain low-level MDB components (from your FragmentStore + TableDescriptorStore):
 * FragmentStore store = ...;            // e.g. JavaFileFragmentStore, ShmemFragmentStore
 * TableDescriptorStore descriptors = ...; // e.g. JsonTableDescriptorStore
 * TransactionManager txMgr = ...;       // e.g. TransactionManagerImpl
 * Path basePath = Path.of("/data/mdb"); // root where namespace dirs live
 *
 * // OLTP with PostgreSQL dialect:
 * MdbDialectDatabase db = DialectEngineFactory.oltp(
 *     store, descriptors, txMgr, basePath,
 *     "my_namespace", "", DialectDatabase.DialectType.POSTGRESQL);
 *
 * // Mixed OLTP + OLAP + Streaming:
 * MdbEngineSet engines = DialectEngineFactory.mixed(
 *     store, descriptors, txMgr, basePath,
 *     "oltp_ns", "olap_ns", "stream_ns",
 *     DialectDatabase.DialectType.POSTGRESQL);
 * }</pre>
 *
 * <p>The factory constructs {@link ColumnStoreRowStore}, {@link MdbSchemaView}, and
 * {@link MdbSchemaEditor} from the provided primitives, then wires everything into the
 * appropriate bridge classes.</p>
 */
public final class DialectEngineFactory {

    private DialectEngineFactory() {}

    // ---- Core builder -------------------------------------------------------

    /**
     * Build the core {@link MdbSqlDatabase} for the given namespace/snapshot.
     */
    public static MdbSqlDatabase core(FragmentStore store,
                                       TableDescriptorStore descriptors,
                                       TransactionManager txManager,
                                       Path basePath,
                                       String namespace,
                                       String snapshot) {
        RowStore rowStore = new ColumnStoreRowStore(store, descriptors);
        SchemaView schemaView = new MdbSchemaView(descriptors, basePath);
        SchemaEditor schemaEditor = new MdbSchemaEditor(descriptors, store);
        return new MdbSqlDatabase(rowStore, schemaView, schemaEditor, txManager, namespace, snapshot);
    }

    /**
     * Build the core {@link MdbSqlDatabase} with a custom {@link RowStore}.
     * Used internally by the distributed factory to inject a
     * {@link RemoteAutoCommitRowStore}.
     */
    static MdbSqlDatabase core(RowStore rowStore,
                                FragmentStore store,
                                TableDescriptorStore descriptors,
                                TransactionManager txManager,
                                Path basePath,
                                String namespace,
                                String snapshot) {
        SchemaView schemaView = new MdbSchemaView(descriptors, basePath);
        SchemaEditor schemaEditor = new MdbSchemaEditor(descriptors, store);
        return new MdbSqlDatabase(rowStore, schemaView, schemaEditor, txManager, namespace, snapshot);
    }

    // ---- OLTP ---------------------------------------------------------------

    /**
     * Creates an OLTP engine backed by MDB, wrapped with the specified SQL dialect.
     *
     * @param store        MDB fragment store
     * @param descriptors  MDB table descriptor store
     * @param txManager    MDB transaction manager
     * @param basePath     filesystem base path used by {@link MdbSchemaView}
     * @param namespace    MDB namespace for this engine
     * @param snapshot     MDB snapshot name; use {@code ""} for live data
     * @param dialect      SQL dialect to apply
     * @return a dialect-aware MDB-backed SQL engine
     */
    public static MdbDialectDatabase oltp(FragmentStore store,
                                           TableDescriptorStore descriptors,
                                           TransactionManager txManager,
                                           Path basePath,
                                           String namespace,
                                           String snapshot,
                                           DialectDatabase.DialectType dialect) {
        MdbSqlDatabase mdbDb = core(store, descriptors, txManager, basePath, namespace, snapshot);
        return new MdbDialectDatabase(mdbDb, dialect);
    }

    /**
     * Convenience overload that uses the live (empty-string) snapshot.
     */
    public static MdbDialectDatabase oltp(FragmentStore store,
                                           TableDescriptorStore descriptors,
                                           TransactionManager txManager,
                                           Path basePath,
                                           String namespace,
                                           DialectDatabase.DialectType dialect) {
        return oltp(store, descriptors, txManager, basePath, namespace, "", dialect);
    }

    // ---- OLAP ---------------------------------------------------------------

    /**
     * Creates an OLAP engine backed by MDB.
     */
    public static OlapMdbDatabase olap(FragmentStore store,
                                        TableDescriptorStore descriptors,
                                        TransactionManager txManager,
                                        Path basePath,
                                        String namespace,
                                        String snapshot) {
        MdbSqlDatabase mdbDb = core(store, descriptors, txManager, basePath, namespace, snapshot);
        return new OlapMdbDatabase(mdbDb);
    }

    /**
     * Convenience overload using the live snapshot.
     */
    public static OlapMdbDatabase olap(FragmentStore store,
                                        TableDescriptorStore descriptors,
                                        TransactionManager txManager,
                                        Path basePath,
                                        String namespace) {
        return olap(store, descriptors, txManager, basePath, namespace, "");
    }

    // ---- Streaming ----------------------------------------------------------

    /**
     * Creates a streaming engine backed by MDB.
     */
    public static StreamingMdbDatabase streaming(FragmentStore store,
                                                  TableDescriptorStore descriptors,
                                                  TransactionManager txManager,
                                                  Path basePath,
                                                  String namespace,
                                                  String snapshot) {
        MdbSqlDatabase mdbDb = core(store, descriptors, txManager, basePath, namespace, snapshot);
        return new StreamingMdbDatabase(mdbDb);
    }

    /**
     * Convenience overload using the live snapshot.
     */
    public static StreamingMdbDatabase streaming(FragmentStore store,
                                                  TableDescriptorStore descriptors,
                                                  TransactionManager txManager,
                                                  Path basePath,
                                                  String namespace) {
        return streaming(store, descriptors, txManager, basePath, namespace, "");
    }

    // ---- Mixed (OLTP + OLAP + Streaming) ------------------------------------

    /**
     * Creates all three engine flavours sharing the same MDB store but operating over
     * separate namespaces.
     *
     * @param store          MDB fragment store shared by all engines
     * @param descriptors    MDB table descriptor store
     * @param txManager      MDB transaction manager
     * @param basePath       filesystem base path
     * @param oltpNamespace  namespace for OLTP tables
     * @param olapNamespace  namespace for OLAP / analytical tables
     * @param streamNamespace namespace for streaming tables
     * @param dialect        SQL dialect for the OLTP engine
     * @return an {@link MdbEngineSet} containing all three engines
     */
    public static MdbEngineSet mixed(FragmentStore store,
                                      TableDescriptorStore descriptors,
                                      TransactionManager txManager,
                                      Path basePath,
                                      String oltpNamespace,
                                      String olapNamespace,
                                      String streamNamespace,
                                      DialectDatabase.DialectType dialect) {
        MdbDialectDatabase oltp = oltp(store, descriptors, txManager, basePath, oltpNamespace, dialect);
        OlapMdbDatabase olap = olap(store, descriptors, txManager, basePath, olapNamespace);
        StreamingMdbDatabase streaming = streaming(store, descriptors, txManager, basePath, streamNamespace);
        return new MdbEngineSet(oltp, olap, streaming);
    }

    // ---- Distributed --------------------------------------------------------

    /**
     * Creates a {@link MdbDialectDatabase} backed by a distributed MDB cluster.
     *
     * <p>The node role (MASTER or REMOTE) is determined from
     * {@code clusterConfig.localNode().role()}:
     * <ul>
     *   <li><b>MASTER</b> — uses {@link ssg.mdb.server.FileFragmentStore}; starts
     *       {@link ssg.mdb.distributed.core.MasterCoordinator} and
     *       {@link ssg.mdb.distributed.server.RemoteNodeAcceptor} on
     *       {@code localNode().port() + 1}. Accepts coordination connections from
     *       remote nodes.</li>
     *   <li><b>REMOTE</b> — connects
     *       {@link ssg.mdb.distributed.core.MasterChannel} to
     *       {@code masterNode().host() : masterNode().port() + 1}; wraps the local
     *       store in a {@link ssg.mdb.distributed.core.RemoteFragmentStore} that
     *       pushes committed deltas to the master.</li>
     * </ul>
     *
     * @param clusterConfig   cluster topology — {@code localNode()} determines role
     * @param basePath        local storage path
     * @param descriptorStore schema metadata store
     * @param namespace       default SQL namespace
     * @param dialect         SQL dialect
     * @return a {@link DistributedEngineResult} pairing the {@link DistributedSqlNode}
     *         with the ready-to-use {@link MdbDialectDatabase}; caller owns the
     *         lifecycle (call {@link DistributedEngineResult#close()} to tear down)
     * @throws IOException if networking setup fails (bind, connect, handshake)
     */
    public static DistributedEngineResult distributed(
            ClusterConfig clusterConfig,
            Path basePath,
            TableDescriptorStore descriptorStore,
            String namespace,
            DialectDatabase.DialectType dialect) throws IOException {
        DistributedSqlNode node = DistributedSqlNode.start(clusterConfig, basePath, descriptorStore);
        MdbDialectDatabase db = node.buildDialectDatabase(descriptorStore, basePath, namespace, dialect);
        return new DistributedEngineResult(node, db);
    }

    /**
     * Pairs a {@link DistributedSqlNode} with its {@link MdbDialectDatabase}.
     *
     * <p>Closing this record closes both the database and the node (in that order,
     * ensuring the DB is flushed before coordination channels are torn down).
     */
    public record DistributedEngineResult(DistributedSqlNode node, MdbDialectDatabase db)
            implements AutoCloseable {
        @Override
        public void close() throws Exception {
            try { db.close(); } finally { node.close(); }
        }
    }
}
