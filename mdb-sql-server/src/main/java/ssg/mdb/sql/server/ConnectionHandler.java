package ssg.mdb.sql.server;

import ssg.legoflow.service.channel.DataChannel;

import java.io.IOException;

/**
 * Callback invoked once per accepted TCP connection.
 * <p>
 * Each call runs on its own virtual thread (provided by the transport).
 * The handler is responsible for closing the {@link DataChannel} when
 * processing is complete.
 *
 * @since 1.0.0
 */
@FunctionalInterface
public interface ConnectionHandler {

    /**
     * Called when a new TCP connection has been accepted.
     *
     * @param channel the connected channel; the handler owns the channel lifecycle
     * @throws IOException if an I/O error occurs while processing the connection
     */
    void onConnection(DataChannel channel) throws IOException;
}
