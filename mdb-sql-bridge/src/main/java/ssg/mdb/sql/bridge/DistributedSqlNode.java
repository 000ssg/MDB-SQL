package ssg.mdb.sql.bridge;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.MdbException;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.core.FragmentRegistry;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.core.ColumnStoreRowStore;
import ssg.mdb.tx.Transaction;
import ssg.pex.sql.dialects.DialectDatabase;
import ssg.mdb.distributed.api.ClusterConfig;
import ssg.mdb.distributed.api.NodeDescriptor;
import ssg.mdb.distributed.api.NodeRole;
import ssg.mdb.distributed.core.MasterChannel;
import ssg.mdb.distributed.core.MasterCoordinator;
import ssg.mdb.distributed.server.RemoteNodeAcceptor;
import ssg.mdb.server.FileFragmentStore;
import ssg.mdb.stat.core.NoOpStatsRegistry;
import ssg.mdb.tx.TransactionManagerImpl;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Encapsulates the distributed coordination setup for a MDB-SQL node.
 *
 * <p>For <b>MASTER</b>: creates a {@link FileFragmentStore}, starts
 * {@link MasterCoordinator} and {@link RemoteNodeAcceptor} on
 * {@code localNode().port() + 1}.
 *
 * <p>For <b>REMOTE</b>: creates a {@link MasterChannel} to the master's
 * coordination port ({@code masterNode().port() + 1}), performs the handshake,
 * and wraps the local store in a {@link RemoteFragmentStore} that pushes
 * committed deltas to the master.
 *
 * <p>After construction, {@link #fragmentStore()} and {@link #txManager()} are
 * ready to be handed to {@link DialectEngineFactory}.
 *
 * <p>Implements {@link AutoCloseable}: stops the {@link RemoteNodeAcceptor}
 * (master) or {@link MasterChannel} (remote) on close.
 */
public final class DistributedSqlNode implements AutoCloseable {

    private final ClusterConfig config;
    private final FragmentStore fragmentStore;
    private final DistributedSqlTransactionManager txManager;

    // master-side components (non-null when role == MASTER)
    private MasterCoordinator masterCoordinator;
    private RemoteNodeAcceptor remoteAcceptor;

    // remote-side components (non-null when role == REMOTE)
    private MasterChannel masterChannel;
    private TxAwareRemoteFragmentStore txAwareStore;  // for building dialect db with custom RowStore

    private DistributedSqlNode(ClusterConfig config, FragmentStore store,
                               DistributedSqlTransactionManager txManager) {
        this.config = config;
        this.fragmentStore = store;
        this.txManager = txManager;
    }

    /**
     * Start a distributed SQL node based on the provided cluster config.
     *
     * @param config        cluster topology; {@code localNode().role()} determines
     *                      MASTER or REMOTE behaviour
     * @param basePath      local storage path for fragment files
     * @param descriptorStore schema metadata store
     * @return a fully started {@link DistributedSqlNode}
     * @throws IOException if networking setup fails (bind, connect, handshake)
     */
    public static DistributedSqlNode start(ClusterConfig config, Path basePath,
                                           TableDescriptorStore descriptorStore)
            throws IOException {
        NodeRole role = config.localNode().role();
        return switch (role) {
            case MASTER -> startMaster(config, basePath, descriptorStore);
            case REMOTE -> startRemote(config, basePath, descriptorStore);
        };
    }

    private static DistributedSqlNode startMaster(ClusterConfig config, Path basePath,
                                                   TableDescriptorStore descriptorStore)
            throws IOException {
        // AutoMaterializingFragmentStore materializes each committed delta into _live
        // so that SQL reads (which use the live snapshot) see remote-committed data immediately.
        AutoMaterializingFragmentStore fileStore = new AutoMaterializingFragmentStore(basePath);
        FragmentRegistry registry = new FragmentRegistry();

        TransactionManagerImpl txImpl = new TransactionManagerImpl(fileStore, registry);
        txImpl.setTableDescriptorStore(descriptorStore);

        DistributedSqlTransactionManager txMgr =
                new DistributedSqlTransactionManager(txImpl, NodeRole.MASTER);

        MasterCoordinator coordinator = new MasterCoordinator(
                fileStore, basePath, new NoOpStatsRegistry(),
                config.localNode().nodeId());

        int coordPort = config.localNode().port() + 1;
        RemoteNodeAcceptor acceptor = new RemoteNodeAcceptor(coordPort, coordinator, "_live");
        acceptor.start();

        DistributedSqlNode node = new DistributedSqlNode(config, fileStore, txMgr);
        node.masterCoordinator = coordinator;
        node.remoteAcceptor = acceptor;
        return node;
    }

    private static DistributedSqlNode startRemote(ClusterConfig config, Path basePath,
                                                   TableDescriptorStore descriptorStore)
            throws IOException {
        NodeDescriptor masterDesc = config.masterNode();
        int masterCoordPort = masterDesc.port() + 1;

        MasterChannel channel = new MasterChannel(
                masterDesc.host(), masterCoordPort, config.localNode().nodeId());
        channel.connect();
        channel.handshake("_live");

        // TxAwareRemoteFragmentStore routes live-snapshot writes to the active tx dir,
        // enabling delta-push to master on commit.
        TxAwareRemoteFragmentStore remoteStore = new TxAwareRemoteFragmentStore(basePath, channel);
        FragmentRegistry registry = new FragmentRegistry();

        TransactionManagerImpl txImpl = new TransactionManagerImpl(remoteStore, registry);
        txImpl.setTableDescriptorStore(descriptorStore);

        // RemoteTransactionManager activates the tx dir on begin and calls commitDelta on commit.
        RemoteTransactionManager txMgr = new RemoteTransactionManager(txImpl, remoteStore);

        DistributedSqlNode node = new DistributedSqlNode(config, remoteStore,
                new DistributedSqlTransactionManager(txImpl, NodeRole.REMOTE) {
                    @Override
                    public void commit(Transaction tx, String targetSnapshot) throws MdbException {
                        txMgr.commit(tx, targetSnapshot);
                    }

                    @Override
                    public Transaction begin(String baseSnapshot) throws MdbException {
                        return txMgr.begin(baseSnapshot);
                    }

                    @Override
                    public Transaction beginNested(Transaction parent) throws MdbException {
                        return txMgr.beginNested(parent);
                    }

                    @Override
                    public void rollback(Transaction tx) throws MdbException {
                        txMgr.rollback(tx);
                    }
                });
        node.masterChannel = channel;
        node.txAwareStore = remoteStore;
        return node;
    }

    /**
     * Builds the {@link MdbDialectDatabase} for this node.
     *
     * <p>For REMOTE nodes, wraps the {@link ColumnStoreRowStore} in a
     * {@link RemoteAutoCommitRowStore} so that each DML statement auto-pushes its delta
     * to the master node.
     *
     * <p>For MASTER nodes, delegates to the standard factory path.
     */
    MdbDialectDatabase buildDialectDatabase(TableDescriptorStore descriptorStore, Path basePath,
                                            String namespace, DialectDatabase.DialectType dialect) {
        if (role() == NodeRole.REMOTE && txAwareStore != null) {
            ColumnStoreRowStore colStore = new ColumnStoreRowStore(txAwareStore, descriptorStore);
            RemoteAutoCommitRowStore autoCommit = new RemoteAutoCommitRowStore(colStore, txAwareStore);
            MdbSqlDatabase db = DialectEngineFactory.core(autoCommit, txAwareStore, descriptorStore,
                    txManager(), basePath, namespace, "");
            return new MdbDialectDatabase(db, dialect);
        }
        return DialectEngineFactory.oltp(fragmentStore, descriptorStore, txManager(),
                basePath, namespace, dialect);
    }

    /** The fragment store for this node (FileFragmentStore for master, TxAwareRemoteFragmentStore for remote). */
    public FragmentStore fragmentStore() { return fragmentStore; }

    /** The transaction manager for this node; wraps RemoteCommitException → MdbException. */
    public DistributedSqlTransactionManager txManager() { return txManager; }

    /** The role of this node (MASTER or REMOTE). */
    public NodeRole role() { return config.localNode().role(); }

    /** The cluster configuration. */
    public ClusterConfig config() { return config; }

    /** The MasterCoordinator for this node (non-null only on MASTER). */
    public MasterCoordinator masterCoordinator() { return masterCoordinator; }

    /** The MasterChannel for this node (non-null only on REMOTE). */
    public MasterChannel masterChannel() { return masterChannel; }

    @Override
    public void close() {
        if (remoteAcceptor != null) {
            try { remoteAcceptor.close(); } catch (Exception ignored) {}
        }
        if (masterChannel != null) {
            try { masterChannel.close(); } catch (Exception ignored) {}
        }
    }
}
