package ssg.mdb.sql.server;

import java.io.IOException;

/**
 * Abstraction for the TCP transport layer used by {@link MdbSqlServer}.
 * <p>
 * Implementations may use blocking I/O, NIO, or external frameworks
 * (e.g. lego-flow) for connection management. The transport's sole
 * responsibility is to accept incoming TCP connections and deliver each one
 * to the provided {@link ConnectionHandler}.
 *
 * <h3>Lifecycle</h3>
 * <ol>
 *   <li>Construct the transport with host/port configuration.</li>
 *   <li>Call {@link #start(ConnectionHandler)} — binds the server socket and
 *       begins accepting connections.</li>
 *   <li>Call {@link #stop()} (or {@link #close()}) to shut down gracefully.</li>
 * </ol>
 *
 * <h3>Thread Safety</h3>
 * Implementations must be thread-safe. {@link #start} and {@link #stop} may
 * be called from different threads.
 *
 * @since 1.0.0
 */
public interface NetworkTransport extends AutoCloseable {

    /**
     * Starts accepting connections and dispatches each new connection to the
     * supplied handler.
     *
     * @param handler called once per accepted TCP connection; must not be {@code null}
     * @throws IOException           if the server socket cannot be bound
     * @throws IllegalStateException if already running or already closed
     */
    void start(ConnectionHandler handler) throws IOException;

    /**
     * Stops accepting new connections and releases all resources.
     * Already-established sessions are allowed to finish naturally.
     */
    void stop();

    /**
     * Returns the actual bound port.
     * This is especially useful when port {@code 0} was configured (ephemeral port).
     *
     * @return the local port number this transport is bound to
     * @throws IllegalStateException if not yet started
     */
    int port();

    /**
     * Returns {@code true} if the transport is currently accepting connections.
     *
     * @return running state
     */
    boolean isRunning();

    /**
     * Closes this transport. Delegates to {@link #stop()}.
     */
    @Override
    default void close() {
        stop();
    }
}
