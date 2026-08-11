package ssg.mdb.sql.server;

import ssg.mdb.sql.bridge.DistributedSqlNode;

import java.io.IOException;
import java.util.logging.Logger;

/**
 * TCP server that accepts PostgreSQL wire protocol connections and spawns
 * a {@link PgWireSession} per connection.
 * <p>
 * The networking layer is fully abstracted behind {@link NetworkTransport}.
 * By default a {@link BlockingTransport} is used (blocking NIO + virtual threads).
 * To use lego-flow's NIO integration, pass a {@link LegoFlowTransport} to
 * {@link #start(MdbSqlServerConfig, NetworkTransport)}.
 *
 * <p>If {@link MdbSqlServerConfig#clusterConfig()} is non-null, the server starts
 * a distributed MDB node (MASTER or REMOTE) before accepting connections.
 * The effective config (with the distributed {@code fragmentStore} and
 * {@code txManager} injected) is used for all sessions.
 *
 * <h3>Lifecycle</h3>
 * <pre>{@code
 * // Default (BlockingTransport)
 * try (MdbSqlServer server = MdbSqlServer.start(config)) {
 *     // server running
 * }
 *
 * // With lego-flow transport
 * NetworkTransport transport = new LegoFlowTransport("localhost", 0);
 * try (MdbSqlServer server = MdbSqlServer.start(config, transport)) {
 *     // server running with lego-flow
 * }
 * }</pre>
 *
 * @since 1.0.0
 */
public class MdbSqlServer implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(MdbSqlServer.class.getName());

    private final NetworkTransport transport;
    private final MdbSqlServerConfig config;
    private DistributedSqlNode distributedNode;

    private MdbSqlServer(NetworkTransport transport, MdbSqlServerConfig config) {
        this.transport = transport;
        this.config = config;
    }

    /**
     * Starts the server using the default {@link BlockingTransport}.
     * If {@code config.port()} is {@code 0}, an ephemeral port is chosen.
     *
     * @param config server configuration; must not be {@code null}
     * @return a running {@link MdbSqlServer}
     * @throws IOException if the server socket cannot be bound
     */
    public static MdbSqlServer start(MdbSqlServerConfig config) throws IOException {
        return start(config, new BlockingTransport(config.host(), config.port()));
    }

    /**
     * Starts the server using the supplied {@link NetworkTransport}.
     * This factory method is the primary extension point: pass a
     * {@link LegoFlowTransport} (or any custom implementation) to override
     * the default blocking transport.
     *
     * <p>If {@code config.clusterConfig()} is non-null, a {@link DistributedSqlNode}
     * is started and its {@code fragmentStore} / {@code txManager} override the
     * values in {@code config} for all sessions.
     *
     * @param config    server configuration; must not be {@code null}
     * @param transport network transport to use; must not be {@code null}
     * @return a running {@link MdbSqlServer}
     * @throws IOException if the transport fails to bind or distributed setup fails
     */
    public static MdbSqlServer start(MdbSqlServerConfig config, NetworkTransport transport)
            throws IOException {
        MdbSqlServerConfig effectiveConfig = config;

        MdbSqlServer server = new MdbSqlServer(transport, effectiveConfig);

        if (config.clusterConfig() != null) {
            DistributedSqlNode node = DistributedSqlNode.start(
                    config.clusterConfig(), config.basePath(), config.descriptorStore());
            // Build an overriding config that replaces fragmentStore and txManager
            // with the distributed versions, so every PgWireSession uses them.
            final MdbSqlServerConfig distConfig = MdbSqlServerConfig.builder()
                    .host(config.host())
                    .port(config.port())
                    .defaultDialect(config.defaultDialect())
                    .olapEnabled(config.olapEnabled())
                    .streamingEnabled(config.streamingEnabled())
                    .defaultNamespace(config.defaultNamespace())
                    .fragmentStore(node.fragmentStore())
                    .descriptorStore(config.descriptorStore())
                    .txManager(node.txManager())
                    .basePath(config.basePath())
                    .clusterConfig(config.clusterConfig())
                    .build();
            MdbSqlServer distributedServer = new MdbSqlServer(transport, distConfig);
            distributedServer.distributedNode = node;
            transport.start(channel -> new PgWireSession(channel, distConfig).run());
            LOG.info("MdbSqlServer (distributed/" + node.role() + ") started on port "
                    + transport.port() + " using " + transport.getClass().getSimpleName());
            return distributedServer;
        }

        final MdbSqlServerConfig finalConfig = effectiveConfig;
        transport.start(channel -> new PgWireSession(channel, finalConfig).run());
        LOG.info("MdbSqlServer started on port " + transport.port()
                + " using " + transport.getClass().getSimpleName());
        return server;
    }

    /**
     * Returns the actual bound port.
     * Useful when port {@code 0} was configured (ephemeral port).
     *
     * @return the port this server is listening on
     */
    public int port() {
        return transport.port();
    }

    /**
     * Returns the {@link NetworkTransport} backing this server.
     *
     * @return the transport
     */
    public NetworkTransport transport() {
        return transport;
    }

    /**
     * Returns the {@link DistributedSqlNode} if this server was started with a
     * cluster config, or {@code null} for standalone servers.
     *
     * @return the distributed node, or {@code null}
     */
    public DistributedSqlNode distributedNode() {
        return distributedNode;
    }

    /**
     * Gracefully stops the server by delegating to {@link NetworkTransport#stop()},
     * then closes the distributed node if present.
     */
    public void stop() {
        transport.stop();
        if (distributedNode != null) {
            try { distributedNode.close(); } catch (Exception ignored) {}
        }
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        stop();
    }
}
