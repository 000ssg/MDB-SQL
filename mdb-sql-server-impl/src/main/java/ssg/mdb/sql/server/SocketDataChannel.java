package ssg.mdb.sql.server;

import ssg.legoflow.service.channel.DataChannel;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;

/**
 * {@link DataChannel} adapter that wraps a blocking {@link SocketChannel}.
 * <p>
 * Because the channel is in blocking mode there is no {@link java.nio.channels.Selector}
 * involved, so {@link #getSelectionKey()} always returns {@code null}.
 * <p>
 * Call {@link #channel()} to obtain the underlying {@code SocketChannel}
 * when an {@link java.io.InputStream}/{@link java.io.OutputStream} view is
 * needed (via {@link java.nio.channels.Channels#newInputStream}/{@code newOutputStream}).
 *
 * @since 1.0.0
 */
public class SocketDataChannel implements DataChannel {

    private final SocketChannel channel;

    /**
     * Constructs a {@code SocketDataChannel} wrapping the given channel.
     *
     * @param channel a blocking-mode {@link SocketChannel}; must not be {@code null}
     */
    public SocketDataChannel(SocketChannel channel) {
        this.channel = channel;
    }

    /** {@inheritDoc} */
    @Override
    public int read(ByteBuffer buffer) throws IOException {
        return channel.read(buffer);
    }

    /** {@inheritDoc} */
    @Override
    public int write(ByteBuffer buffer) throws IOException {
        return channel.write(buffer);
    }

    /** {@inheritDoc} */
    @Override
    public boolean isOpen() {
        return channel.isOpen();
    }

    /**
     * Always returns {@code null} — blocking-mode channels are not registered
     * with a {@link java.nio.channels.Selector}.
     *
     * @return {@code null}
     */
    @Override
    public SelectionKey getSelectionKey() {
        return null;
    }

    /** {@inheritDoc} */
    @Override
    public void close() throws IOException {
        channel.close();
    }

    /**
     * Returns the underlying {@link SocketChannel}.
     * Use {@link java.nio.channels.Channels#newInputStream(java.nio.channels.ReadableByteChannel)}
     * and {@link java.nio.channels.Channels#newOutputStream(java.nio.channels.WritableByteChannel)}
     * to obtain stream views.
     *
     * @return the wrapped {@link SocketChannel}
     */
    public SocketChannel channel() {
        return channel;
    }
}
