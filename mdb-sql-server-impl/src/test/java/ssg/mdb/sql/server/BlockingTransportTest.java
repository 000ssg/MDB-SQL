package ssg.mdb.sql.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ssg.legoflow.service.channel.DataChannel;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lifecycle tests for {@link BlockingTransport} on an ephemeral port
 * (port 0) — no fixed ports, no external services.
 */
class BlockingTransportTest {

    private BlockingTransport transport;

    @AfterEach
    void tearDown() {
        if (transport != null) {
            transport.stop();
        }
    }

    @Test
    void port_beforeStart_throwsIllegalState() {
        transport = new BlockingTransport("localhost", 0);
        assertThatThrownBy(transport::port)
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void start_bindsEphemeralPortAndIsRunning() throws IOException {
        transport = new BlockingTransport("localhost", 0);
        transport.start(handler());

        assertThat(transport.isRunning()).isTrue();
        assertThat(transport.port()).isGreaterThan(0);
    }

    @Test
    void doubleStart_throwsIllegalState() throws IOException {
        transport = new BlockingTransport("localhost", 0);
        transport.start(handler());
        assertThatThrownBy(() -> transport.start(handler()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already running");
    }

    @Test
    void acceptsConnection_dispatchesHandlerAndCountsIt() throws Exception {
        CountDownLatch dispatched = new CountDownLatch(1);
        AtomicReference<DataChannel> seen = new AtomicReference<>();
        transport = new BlockingTransport("localhost", 0);
        transport.start(channel -> {
            seen.set(channel);
            dispatched.countDown();
        });

        try (Socket client = new Socket()) {
            client.connect(new InetSocketAddress("localhost", transport.port()), 5_000);

            // The handler runs on the transport's dispatch thread and the transport
            // closes the channel as soon as the handler returns — so only assert
            // that the handler saw a channel; its open-state is a race.
            assertThat(dispatched.await(10, TimeUnit.SECONDS))
                    .as("handler must be dispatched").isTrue();
            assertThat(transport.connectionCount()).isEqualTo(1);
            assertThat(seen.get()).isNotNull();
        }
    }

    @Test
    void stop_isIdempotentAndNotRunning() throws IOException {
        transport = new BlockingTransport("localhost", 0);
        transport.start(handler());
        transport.stop();
        assertThat(transport.isRunning()).isFalse();
        transport.stop(); // second call is a no-op
        assertThat(transport.isRunning()).isFalse();
    }

    @Test
    void close_delegatesToStop() throws IOException {
        transport = new BlockingTransport("localhost", 0);
        transport.start(handler());
        transport.close();
        assertThat(transport.isRunning()).isFalse();
    }

    private static ConnectionHandler handler() {
        return channel -> { /* no-op */ };
    }
}
