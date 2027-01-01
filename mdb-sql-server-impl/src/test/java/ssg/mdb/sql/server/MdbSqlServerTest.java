package ssg.mdb.sql.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end tests of {@link MdbSqlServer} over a real TCP socket on an
 * ephemeral port (port 0). Covers the {@link SocketDataChannel} fast path
 * (the {@code Channels.newInputStream/OutputStream} branch of
 * {@link PgWireSession#run()}) that the scripted-channel tests in
 * {@link PgWireSessionTest} do not exercise.
 */
class MdbSqlServerTest {

    @TempDir
    Path tempDir;

    private MdbSqlServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private MdbSqlServerConfig config() {
        return MdbSqlServerConfig.builder()
                .host("localhost")
                .port(0)
                .fragmentStore(new InMemoryFragmentStore())
                .descriptorStore(new FileTableDescriptorStore(tempDir.resolve("desc")))
                .basePath(tempDir.resolve("data"))
                .defaultNamespace("public")
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .build();
    }

    @Test
    void start_standalone_bindsEphemeralPortAndStops() throws Exception {
        server = MdbSqlServer.start(config());

        assertThat(server.port()).isGreaterThan(0);
        assertThat(server.transport()).isInstanceOf(BlockingTransport.class);
        assertThat(server.distributedNode()).isNull();

        server.stop();
        assertThat(server.transport().isRunning()).isFalse();
    }

    @Test
    void realClient_startupHandshakeAndSimpleQuery() throws Exception {
        server = MdbSqlServer.start(config());

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", server.port()), 10_000);
            socket.setSoTimeout(10_000);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());

            // Startup packet
            byte[] params = "user\0test\0\0".getBytes(StandardCharsets.UTF_8);
            out.writeInt(8 + params.length);
            out.writeInt(196608); // protocol 3.0
            out.write(params);
            out.flush();

            // AuthenticationOk
            assertThat(readMessage(in).type()).isEqualTo('R');
            // Parameter statuses, BackendKeyData, then ReadyForQuery — scan to it
            WireMessage m;
            while (true) {
                m = readMessage(in);
                if (m.type() == 'Z') break;
            }
            assertThat(new String(m.payload(), StandardCharsets.UTF_8)).isEqualTo("I");

            // DDL + DML over the real socket
            sendQuery(out, "CREATE TABLE t (id INT)");
            expectCommandComplete(in, "CREATE");
            sendQuery(out, "INSERT INTO t VALUES (1)");
            expectCommandComplete(in, "INSERT 0 1");

            // SELECT: RowDescription + DataRow + CommandComplete + ReadyForQuery
            sendQuery(out, "SELECT id FROM t");
            assertThat(readMessage(in).type()).isEqualTo('T');
            assertThat(readMessage(in).type()).isEqualTo('D');
            WireMessage selectComplete = readMessage(in);
            assertThat(selectComplete.type()).isEqualTo('C');
            assertThat(new String(selectComplete.payload(), StandardCharsets.UTF_8).trim())
                    .isEqualTo("SELECT 1");
            assertThat(readMessage(in).type()).isEqualTo('Z');
        }
    }

    private static void sendQuery(DataOutputStream out, String sql) throws Exception {
        byte[] query = sql.getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[1 + query.length]; // null-terminated
        System.arraycopy(query, 0, payload, 0, query.length);
        out.writeByte('Q');
        out.writeInt(4 + payload.length);
        out.write(payload);
        out.flush();
    }

    private static void expectCommandComplete(DataInputStream in, String tag) throws Exception {
        WireMessage m = readMessage(in);
        assertThat(m.type()).isEqualTo('C');
        String actual = new String(m.payload(), StandardCharsets.UTF_8).trim();
        assertThat(actual).isEqualTo(tag);
        assertThat(readMessage(in).type()).isEqualTo('Z'); // every simple query ends with ReadyForQuery
    }

    /** Reads one wire message (type byte + int length + payload). */
    private static WireMessage readMessage(DataInputStream in) throws Exception {
        char type = (char) in.readUnsignedByte();
        int len = in.readInt();
        byte[] payload = new byte[Math.max(0, len - 4)];
        in.readFully(payload);
        return new WireMessage(type, payload);
    }

    private record WireMessage(char type, byte[] payload) {}
}
