package ssg.mdb.sql.server;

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
 * Default {@link NetworkTransport} implementation using blocking NIO with
 * {@linkplain Executors#newVirtualThreadPerTaskExecutor() virtual threads}.
 * <p>
 * A {@link ServerSocketChannel} is opened in blocking mode.  Each accepted
 * connection is wrapped in a {@link SocketDataChannel} and dispatched to the
 * {@link ConnectionHandler} on its own virtual thread.
 *
 * <h3>Usage</h3>
 * <pre>{@code
 * NetworkTransport transport = new BlockingTransport("localhost", 5432);
 * transport.start(channel -> new PgWireSession(channel, config).run());
 * // ...
 * transport.stop();
 * }</pre>
 *
 * @since 1.0.0
 */
public class BlockingTransport implements NetworkTransport {

    private static final Logger LOG = Logger.getLogger(BlockingTransport.class.getName());

    private final String host;
    private final int requestedPort;
    private final ServerSocketChannel preBound;

    private volatile boolean running = false;
    private ServerSocketChannel serverChannel;
    private ExecutorService executor;
    private final AtomicLong connectionCount = new AtomicLong();

    /**
     * Constructs a {@code BlockingTransport} that will bind to the given host and port.
     *
     * @param host the host/address to bind to (e.g. {@code "localhost"} or {@code "0.0.0.0"})
     * @param port the port to bind to; {@code 0} selects an ephemeral port
     */
    public BlockingTransport(String host, int port) {
        this.host = host;
        this.requestedPort = port;
        this.preBound = null;
    }

    /**
     * Constructs a {@code BlockingTransport} that adopts an already-bound
     * server channel. {@link #start} uses the channel as-is — it opens and
     * binds nothing — and {@link #port} reports the channel's bound port.
     * <p>
     * Use this when the port must be secured <em>before</em> the transport is
     * created: on Windows, just-freed ephemeral ports are recycled to the next
     * socket that binds port 0, so a probe-then-bind sequence can lose the
     * port between the probe and the bind.
     *
     * @param preBoundChannel an already-bound server channel (blocking mode,
     *     {@code SO_REUSEADDR} set); closed by {@link #stop}
     */
    public BlockingTransport(ServerSocketChannel preBoundChannel) {
        this.host = null;
        this.requestedPort = 0;
        this.preBound = preBoundChannel;
    }

    /** {@inheritDoc} */
    @Override
    public synchronized void start(ConnectionHandler handler) throws IOException {
        if (running) {
            throw new IllegalStateException("Transport is already running");
        }
        if (preBound != null) {
            serverChannel = preBound;
        } else {
            serverChannel = ServerSocketChannel.open();
            serverChannel.configureBlocking(true);
            serverChannel.socket().setReuseAddress(true);
            serverChannel.bind(new InetSocketAddress(host, requestedPort));
        }
        LOG.info("BlockingTransport listening on " + serverChannel.getLocalAddress());

        executor = Executors.newVirtualThreadPerTaskExecutor();
        running = true;

        // Accept loop on its own virtual thread
        executor.submit(() -> acceptLoop(handler));
    }

    /** {@inheritDoc} */
    @Override
    public synchronized void stop() {
        if (!running) return;
        running = false;
        try {
            serverChannel.close();
        } catch (IOException ignored) {}
        if (executor != null) {
            executor.shutdownNow();
        }
        LOG.info("BlockingTransport stopped. Total connections served: " + connectionCount.get());
    }

    /** {@inheritDoc} */
    @Override
    public int port() {
        if (serverChannel == null || !serverChannel.isOpen()) {
            throw new IllegalStateException("Transport not started");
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
     * Returns the total number of connections that have been accepted.
     *
     * @return connection count since {@link #start} was called
     */
    public long connectionCount() {
        return connectionCount.get();
    }

    private void acceptLoop(ConnectionHandler handler) {
        while (running) {
            try {
                SocketChannel client = serverChannel.accept();
                if (client == null) continue;
                client.configureBlocking(true);
                client.socket().setTcpNoDelay(true);

                long id = connectionCount.incrementAndGet();
                SocketDataChannel channel = new SocketDataChannel(client);

                executor.submit(() -> {
                    try {
                        handler.onConnection(channel);
                    } catch (IOException e) {
                        if (channel.isOpen()) {
                            LOG.log(Level.WARNING, "Error handling connection #" + id, e);
                        }
                    } finally {
                        try { channel.close(); } catch (IOException ignored) {}
                    }
                });
            } catch (IOException e) {
                if (running) {
                    LOG.log(Level.WARNING, "Accept error in BlockingTransport", e);
                }
            }
        }
    }
}
