package ssg.mdb.sql.server;

import ssg.legoflow.service.DefaultServiceContext;
import ssg.legoflow.service.ServiceContext;
import ssg.legoflow.service.user.ServiceUser;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * {@link NetworkTransport} implementation that integrates with lego-flow's
 * service lifecycle and {@link ssg.legoflow.service.channel.DataChannel} abstraction.
 * <p>
 * Like lego-flow's {@code PassThroughConnection}, this transport uses:
 * <ul>
 *   <li>{@link ServerSocketChannel#configureBlocking(boolean) configureBlocking(true)}</li>
 *   <li>{@link Executors#newVirtualThreadPerTaskExecutor()} — one virtual thread per connection</li>
 * </ul>
 * In addition it manages a {@link ServiceContext} whose lifecycle mirrors the
 * transport's own start/stop lifecycle, making it a proper lego-flow citizen.
 *
 * <h3>Statistics</h3>
 * Connection count and active-connection count are tracked via atomic counters
 * accessible through {@link #totalConnectionCount()} and {@link #activeConnectionCount()}.
 *
 * <h3>Usage</h3>
 * <pre>{@code
 * LegoFlowTransport transport = new LegoFlowTransport("localhost", 5432);
 * transport.start(channel -> new PgWireSession(channel, config).run());
 * // ...
 * transport.stop();
 * }</pre>
 *
 * @since 1.0.0
 */
public class LegoFlowTransport implements NetworkTransport {

    private static final Logger LOG = Logger.getLogger(LegoFlowTransport.class.getName());

    private final String host;
    private final int requestedPort;
    private final ServiceContext serviceContext;

    private volatile boolean running = false;
    private ServerSocketChannel serverChannel;
    private ExecutorService executor;

    private final AtomicLong totalConnections = new AtomicLong();
    private final AtomicLong activeConnections = new AtomicLong();

    /**
     * Constructs a {@code LegoFlowTransport} using a default anonymous
     * {@link ServiceContext}.
     *
     * @param host the host/address to bind to
     * @param port the port to bind to; {@code 0} selects an ephemeral port
     */
    public LegoFlowTransport(String host, int port) {
        this(host, port, new DefaultServiceContext(ServiceUser.anonymous()));
    }

    /**
     * Constructs a {@code LegoFlowTransport} with the supplied lego-flow
     * {@link ServiceContext}.
     *
     * @param host           the host/address to bind to
     * @param port           the port to bind to; {@code 0} selects an ephemeral port
     * @param serviceContext the lego-flow service context; must not be {@code null}
     */
    public LegoFlowTransport(String host, int port, ServiceContext serviceContext) {
        this.host = host;
        this.requestedPort = port;
        this.serviceContext = serviceContext;
    }

    /** {@inheritDoc} */
    @Override
    public synchronized void start(ConnectionHandler handler) throws IOException {
        if (running) {
            throw new IllegalStateException("LegoFlowTransport is already running");
        }

        serverChannel = ServerSocketChannel.open();
        serverChannel.configureBlocking(true);
        serverChannel.socket().setReuseAddress(true);
        serverChannel.bind(new InetSocketAddress(host, requestedPort));

        serviceContext.getLogger().info("LegoFlowTransport bound to {}",
                serverChannel.getLocalAddress());

        executor = Executors.newVirtualThreadPerTaskExecutor();
        running = true;

        // Notify lego-flow application scope that the transport has started
        serviceContext.getApplicationScope().setAttribute("transport.state", "RUNNING");
        serviceContext.getApplicationScope().setAttribute("transport.boundAddress",
                serverChannel.getLocalAddress().toString());

        // Accept loop — runs on its own virtual thread
        executor.submit(() -> acceptLoop(handler));
    }

    /** {@inheritDoc} */
    @Override
    public synchronized void stop() {
        if (!running) return;
        running = false;

        // Notify lego-flow application scope
        serviceContext.getApplicationScope().setAttribute("transport.state", "STOPPED");

        try {
            serverChannel.close();
        } catch (IOException ignored) {}

        if (executor != null) {
            executor.shutdownNow();
        }

        serviceContext.getLogger().info(
                "LegoFlowTransport stopped. total={} active={}",
                totalConnections.get(), activeConnections.get());
    }

    /** {@inheritDoc} */
    @Override
    public int port() {
        if (serverChannel == null || !serverChannel.isOpen()) {
            throw new IllegalStateException("LegoFlowTransport not started");
        }
        try {
            return ((InetSocketAddress) serverChannel.getLocalAddress()).getPort();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot determine local port", e);
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean isRunning() {
        return running;
    }

    /**
     * Returns the lego-flow {@link ServiceContext} associated with this transport.
     *
     * @return the service context
     */
    public ServiceContext serviceContext() {
        return serviceContext;
    }

    /**
     * Returns the total number of connections accepted since {@link #start} was called.
     *
     * @return total connection count
     */
    public long totalConnectionCount() {
        return totalConnections.get();
    }

    /**
     * Returns the number of connections that are currently being handled.
     *
     * @return active connection count
     */
    public long activeConnectionCount() {
        return activeConnections.get();
    }

    private void acceptLoop(ConnectionHandler handler) {
        while (running) {
            try {
                SocketChannel client = serverChannel.accept();
                if (client == null) continue;
                client.configureBlocking(true);
                client.socket().setTcpNoDelay(true);

                long id = totalConnections.incrementAndGet();
                activeConnections.incrementAndGet();

                // Record connection accepted in lego-flow statistics (1 byte-unit per connection)
                serviceContext.getStatistics().recordIn(SocketDataChannel.class, 1, 1);

                SocketDataChannel channel = new SocketDataChannel(client);

                // Dispatch to virtual thread — lego-flow pattern
                executor.submit(() -> {
                    try {
                        handler.onConnection(channel);
                    } catch (IOException e) {
                        if (channel.isOpen()) {
                            LOG.log(Level.WARNING,
                                    "Error handling lego-flow connection #" + id, e);
                            serviceContext.handleError(e);
                        }
                    } finally {
                        activeConnections.decrementAndGet();
                        serviceContext.getStatistics().recordOut(SocketDataChannel.class, 1, 1);
                        try { channel.close(); } catch (IOException ignored) {}
                    }
                });
            } catch (IOException e) {
                if (running) {
                    LOG.log(Level.WARNING, "Accept error in LegoFlowTransport", e);
                    serviceContext.handleError(e);
                }
            }
        }
    }
}
