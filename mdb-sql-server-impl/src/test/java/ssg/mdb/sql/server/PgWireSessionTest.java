package ssg.mdb.sql.server;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.legoflow.service.channel.DataChannel;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wire-protocol tests for {@link PgWireSession} against a scripted
 * {@link DataChannel} — no socket involved. The generic (non-
 * {@link SocketDataChannel}) stream adapter path is exercised; the
 * real-socket fast path is covered by {@link MdbSqlServerTest}.
 */
class PgWireSessionTest {

    private static final int PROTOCOL_V3 = 196608;      // 3.0
    private static final int SSL_REQUEST = 80877103;    // 8.0.877103

    @TempDir
    Path tempDir;

    private InMemoryFragmentStore fragmentStore;
    private MdbSqlServerConfig config;

    @BeforeEach
    void setUp() {
        fragmentStore = new InMemoryFragmentStore();
        config = MdbSqlServerConfig.builder()
                .fragmentStore(fragmentStore)
                .descriptorStore(new FileTableDescriptorStore(tempDir))
                .basePath(tempDir.resolve("data"))
                .defaultNamespace("public")
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .build();
    }

    // ------------------------------------------------------------------
    // Startup phase
    // ------------------------------------------------------------------

    @Test
    void startup_repliesAuthOkParameterStatusesAndReadyForQuery() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs.get(0).type()).isEqualTo('R');
        assertThat(msgs.get(0).payload()).isEqualTo(new byte[]{0, 0, 0, 0}); // AuthenticationOk
        assertThat(msgs).filteredOn(m -> m.type() == 'S').hasSize(7);
        assertThat(namesOf(msgs, 'S'))
                .containsExactly("server_version", "client_encoding", "server_encoding",
                        "DateStyle", "TimeZone", "integer_datetimes", "standard_conforming_strings");
        assertThat(msgs).filteredOn(m -> m.type() == 'K').hasSize(1); // BackendKeyData
        assertThat(msgs.get(msgs.size() - 1).type()).isEqualTo('Z');
        assertThat(msgs.get(msgs.size() - 1).payload()).isEqualTo(new byte[]{'I'}); // idle
    }

    @Test
    void sslRequest_isDeniedThenRealStartupProceeds() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(sslRequestPacket());
        ch.script(startupPacket("user", "test"));

        byte[] raw = runSessionRaw(ch);

        assertThat(raw[0]).isEqualTo((byte) 'N'); // SSLRequest denied (raw byte, not a message)
        List<WireMessage> msgs = parseMessages(java.util.Arrays.copyOfRange(raw, 1, raw.length));
        assertThat(msgs.get(0).type()).isEqualTo('R');
        assertThat(msgs.get(msgs.size() - 1).type()).isEqualTo('Z');
    }

    @Test
    void unsupportedProtocolVersion_repliesErrorAndTerminates() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacketRaw(9999, "user", "test"));

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs).filteredOn(m -> m.type() == 'E').hasSize(1);
        String errorBody = new String(msgs.get(0).payload(), StandardCharsets.UTF_8);
        assertThat(errorBody).contains("08P01").contains("ERROR");
        // The session must end: the startup payload is consumed so it cannot be
        // misread as messages, and the connection is closed after the error.
        assertThat(ch.isOpen()).as("channel must be closed after failed startup").isFalse();
    }

    @Test
    void malformedMessageLength_repliesErrorAndTerminates() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        // Frame header with a hostile length (0xFFFFFFFF) and no payload:
        // without a length guard the session would try to allocate ~2 GiB.
        byte[] malformedHeader = new byte[5];
        malformedHeader[0] = 'Q';
        malformedHeader[1] = malformedHeader[2] = malformedHeader[3] = malformedHeader[4] = (byte) 0xFF;
        ch.script(malformedHeader);

        List<WireMessage> msgs = runSession(ch);

        WireMessage err = msgs.stream().filter(m -> m.type() == 'E').findFirst().orElseThrow();
        assertThat(new String(err.payload(), StandardCharsets.UTF_8))
                .contains("08P01").contains("Malformed message length");
        assertThat(ch.isOpen()).as("channel must be closed after malformed frame").isFalse();
    }

    // ------------------------------------------------------------------
    // Simple query protocol
    // ------------------------------------------------------------------

    @Test
    void simpleQuery_ddlDmlSelect_fullExchange() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("CREATE TABLE t (id INT, name TEXT)"));
        ch.script(query("INSERT INTO t VALUES (1, 'alpha')"));
        ch.script(query("INSERT INTO t VALUES (2, 'beta')"));
        ch.script(query("SELECT id, name FROM t"));

        List<WireMessage> msgs = runSession(ch);

        // DDL: CommandComplete + ReadyForQuery (5 Z's: startup + 4 queries)
        assertThat(msgs).filteredOn(m -> m.type() == 'C').hasSize(4);
        assertThat(tagsOf(msgs)).containsExactly("CREATE", "INSERT 0 1", "INSERT 0 1", "SELECT 2");
        assertThat(msgs).filteredOn(m -> m.type() == 'Z').hasSize(5);
        // SELECT: RowDescription + 2 DataRows before the CommandComplete
        int selectIndex = indexOfTag(msgs, "SELECT 2");
        assertThat(selectIndex).isGreaterThan(0);
        assertThat(msgs.get(selectIndex - 3).type()).isEqualTo('T'); // RowDescription
        byte[] rd = msgs.get(selectIndex - 3).payload();
        assertThat(((rd[0] & 0xFF) << 8) | (rd[1] & 0xFF)).as("field count").isEqualTo(2);
        assertThat(msgs.get(selectIndex - 2).type()).isEqualTo('D');
        assertThat(msgs.get(selectIndex - 1).type()).isEqualTo('D');
        // DataRow payloads carry the text values
        String row1 = new String(msgs.get(selectIndex - 2).payload(), StandardCharsets.UTF_8);
        assertThat(row1).contains("1").contains("alpha");
        String row2 = new String(msgs.get(selectIndex - 1).payload(), StandardCharsets.UTF_8);
        assertThat(row2).contains("2").contains("beta");
    }

    @Test
    void simpleQuery_failure_repliesErrorAndStaysAlive() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("SELECT * FROM table_that_does_not_exist"));
        // session must keep serving after an error
        ch.script(query("CREATE TABLE t (id INT)"));
        ch.script(query("SELECT count(*) FROM t"));

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs).filteredOn(m -> m.type() == 'E').hasSize(1);
        assertThat(tagsOf(msgs)).contains("CREATE").contains("SELECT 1"); // 1 row = the count
    }

    @Test
    void transactionCommands_beginCommitRollback_updateReadyStatus() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("BEGIN"));
        ch.script(query("COMMIT"));
        ch.script(query("BEGIN"));
        ch.script(query("ROLLBACK"));

        List<WireMessage> msgs = runSession(ch);

        assertThat(tagsOf(msgs)).containsExactly("BEGIN", "COMMIT", "BEGIN", "ROLLBACK");
        // ReadyForQuery status byte: I (startup), T (in tx) after BEGIN, I after COMMIT/ROLLBACK
        List<Byte> statuses = msgs.stream().filter(m -> m.type() == 'Z')
                .map(m -> m.payload()[0]).toList();
        assertThat(statuses).containsExactly((byte) 'I', (byte) 'T', (byte) 'I', (byte) 'T', (byte) 'I');
    }

    // ------------------------------------------------------------------
    // Extended query protocol
    // ------------------------------------------------------------------

    @Test
    void extendedQuery_parseBindDescribeExecuteSync_select() throws Exception {
        // Parameter-less extended query: Execute runs the parsed statement as-is
        // (parameter substitution is only wired for the INSERT batch pipeline,
        // which flushes at Sync — see extendedQuery_batchInsert_flushedAtSync).
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("CREATE TABLE t (id INT, name TEXT)"));
        ch.script(query("INSERT INTO t VALUES (7, 'seven')"));
        ch.script(parse("s1", "SELECT id, name FROM t"));
        ch.script(bind("p1", "s1", new String[]{}));
        ch.script(describePortal("p1"));
        ch.script(execute("p1", 0));
        ch.script(sync());

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs).anySatisfy(m -> {
            assertThat(m.type()).isEqualTo('1'); // ParseComplete
        });
        assertThat(msgs).anySatisfy(m -> {
            assertThat(m.type()).isEqualTo('2'); // BindComplete
        });
        assertThat(msgs).anySatisfy(m -> {
            assertThat(m.type()).isEqualTo('n'); // NoData (describe)
        });
        // Execute: DataRow + CommandComplete
        int ccIdx = indexOfTag(msgs, "SELECT 1");
        assertThat(ccIdx).isGreaterThan(0);
        assertThat(msgs.get(ccIdx - 1).type()).isEqualTo('D');
        // Sync: ReadyForQuery
        assertThat(msgs.get(msgs.size() - 1).type()).isEqualTo('Z');
    }

    @Test
    void extendedQuery_batchInsert_flushedAtSync() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("CREATE TABLE t (id INT, name TEXT)"));
        ch.script(parse("ins", "INSERT INTO t VALUES ($1, $2)"));
        ch.script(bind("p1", "ins", new String[]{"1", "alpha"}));
        ch.script(bind("p2", "ins", new String[]{"2", "beta"}));
        ch.script(sync());
        ch.script(query("SELECT count(*) FROM t"));

        List<WireMessage> msgs = runSession(ch);

        // Sync flushes the 2-row batch via executeBatch
        assertThat(tagsOf(msgs)).contains("INSERT 0 2");
        // And the rows really landed
        String row = new String(dataRowPayload(msgs), StandardCharsets.UTF_8);
        assertThat(row).contains("2"); // count = 2
    }

    @Test
    void extendedQuery_executeWithoutParse_repliesError() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupOnlyScript());
        ch.script(execute("p1", 0));

        List<WireMessage> msgs = runSession(ch);

        WireMessage err = msgs.stream().filter(m -> m.type() == 'E').findFirst().orElseThrow();
        assertThat(new String(err.payload(), StandardCharsets.UTF_8)).contains("26000");
    }

    // ------------------------------------------------------------------
    // Other message types
    // ------------------------------------------------------------------

    @Test
    void unknownMessageType_repliesErrorAndStaysAlive() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(query("CREATE TABLE t (id INT)"));
        ch.script(msg('W', new byte[]{1, 2, 3}));
        ch.script(query("SELECT count(*) FROM t"));

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs).filteredOn(m -> m.type() == 'E').hasSize(1);
        assertThat(tagsOf(msgs)).contains("CREATE").contains("SELECT 1"); // 1 row = the count
    }

    @Test
    void closeMessage_repliesCloseComplete() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(msg('C', "S\0p1\0".getBytes(StandardCharsets.UTF_8)));

        List<WireMessage> msgs = runSession(ch);

        assertThat(msgs).filteredOn(m -> m.type() == '3').hasSize(1); // CloseComplete
    }

    @Test
    void terminateMessage_endsSessionWithoutReply() throws Exception {
        ScriptedDataChannel ch = new ScriptedDataChannel();
        ch.script(startupPacket("user", "test"));
        ch.script(msg('X', new byte[0]));

        byte[] raw = runSessionRaw(ch);

        // Only the startup handshake replies; 'X' ends the session
        List<WireMessage> msgs = parseMessages(raw);
        assertThat(msgs).filteredOn(m -> m.type() == 'Z').hasSize(1);
        assertThat(ch.isOpen()).as("channel must be closed by the session").isFalse();
    }

    // ------------------------------------------------------------------
    // Scripted channel + wire helpers
    // ------------------------------------------------------------------

    /** In-memory {@link DataChannel}: scripted request bytes in, captured response bytes out. */
    private static final class ScriptedDataChannel implements DataChannel {
        private final ByteArrayOutputStream script = new ByteArrayOutputStream();
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private int scriptPos = 0;
        private volatile boolean closed = false;

        void script(byte[] bytes) {
            script.writeBytes(bytes);
        }

        @Override
        public synchronized int read(ByteBuffer buffer) throws java.io.IOException {
            int remaining = script.size() - scriptPos;
            if (remaining <= 0) return -1; // EOF — never 0 (the stream adapters would spin)
            int n = Math.min(remaining, buffer.remaining());
            byte[] all = script.toByteArray();
            buffer.put(all, scriptPos, n);
            scriptPos += n;
            return n;
        }

        @Override
        public synchronized int write(ByteBuffer buffer) throws java.io.IOException {
            int n = buffer.remaining();
            byte[] b = new byte[n];
            buffer.get(b);
            output.writeBytes(b);
            return n;
        }

        @Override
        public boolean isOpen() {
            return !closed;
        }

        @Override
        public SelectionKey getSelectionKey() {
            return null;
        }

        @Override
        public synchronized void close() {
            closed = true;
        }
    }

    private byte[] runSessionRaw(ScriptedDataChannel ch) throws Exception {
        // Name the session thread after the TEST METHOD (first frame in this
        // class) so a crash in the thread is attributable to one test.
        String label = "unknown";
        String self = PgWireSessionTest.class.getName();
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            if (e.getClassName().equals(self)) label = e.getMethodName(); // last = test method
        }
        Thread t = new Thread(new PgWireSession(ch, config), "session-" + label);
        t.start();
        t.join(15_000);
        assertThat(t.isAlive()).as("session must terminate").isFalse();
        return ch.output.toByteArray();
    }

    private List<WireMessage> runSession(ScriptedDataChannel ch) throws Exception {
        return parseMessages(runSessionRaw(ch));
    }

    /** Startup with the fixed test params (protocol 3). */
    private static byte[] startupPacket(String... kvParams) {
        return startupPacketRaw(PROTOCOL_V3, kvParams);
    }

    /** Script that is only a startup handshake — for sessions that end right after. */
    private static byte[] startupOnlyScript() {
        return startupPacket("user", "test");
    }

    private static byte[] startupPacketRaw(int version, String... kvParams) {
        ByteArrayOutputStream params = new ByteArrayOutputStream();
        for (String p : kvParams) {
            params.writeBytes(p.getBytes(StandardCharsets.UTF_8));
            params.writeBytes(new byte[]{0});
        }
        params.writeBytes(new byte[]{0}); // terminator
        byte[] paramBytes = params.toByteArray();
        byte[] out = new byte[8 + paramBytes.length];
        putInt(out, 0, 8 + paramBytes.length);
        putInt(out, 4, version);
        System.arraycopy(paramBytes, 0, out, 8, paramBytes.length);
        return out;
    }

    private static byte[] sslRequestPacket() {
        byte[] out = new byte[8];
        putInt(out, 0, 8);
        putInt(out, 4, SSL_REQUEST);
        return out;
    }

    private static byte[] query(String sql) {
        byte[] payload = (sql + '\0').getBytes(StandardCharsets.UTF_8);
        return msg('Q', payload);
    }

    private static byte[] parse(String stmtName, String sql) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes((stmtName + '\0').getBytes(StandardCharsets.UTF_8));
        payload.writeBytes((sql + '\0').getBytes(StandardCharsets.UTF_8));
        payload.writeBytes(new byte[]{0, 0}); // zero param type OIDs
        return msg('P', payload.toByteArray());
    }

    private static byte[] bind(String portal, String stmt, String[] paramValues) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes((portal + '\0').getBytes(StandardCharsets.UTF_8));
        payload.writeBytes((stmt + '\0').getBytes(StandardCharsets.UTF_8));
        payload.writeBytes(new byte[]{0, 0}); // 0 result format codes
        putShort(payload, paramValues.length);
        for (String v : paramValues) {
            byte[] vb = v.getBytes(StandardCharsets.UTF_8);
            putInt(payload, vb.length);
            payload.writeBytes(vb);
        }
        return msg('B', payload.toByteArray());
    }

    private static byte[] describePortal(String portal) {
        byte[] name = (portal + '\0').getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[1 + name.length];
        out[0] = 'P';
        System.arraycopy(name, 0, out, 1, name.length);
        return msg('D', out);
    }

    private static byte[] execute(String portal, long maxRows) {
        byte[] payload = new byte[1 + (portal + '\0').length() + 4];
        payload[0] = 'P';
        System.arraycopy((portal + '\0').getBytes(StandardCharsets.UTF_8), 0, payload, 1,
                (portal + '\0').length());
        putInt(payload, 1 + (portal + '\0').length(), (int) maxRows);
        return msg('E', payload);
    }

    private static byte[] sync() {
        return msg('S', new byte[0]);
    }

    private static byte[] msg(char type, byte[] payload) {
        byte[] out = new byte[5 + payload.length];
        out[0] = (byte) type;
        putInt(out, 1, 4 + payload.length);
        System.arraycopy(payload, 0, out, 5, payload.length);
        return out;
    }

    private record WireMessage(char type, byte[] payload) {}

    private static List<WireMessage> parseMessages(byte[] raw) {
        List<WireMessage> msgs = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(raw);
        while (buf.hasRemaining()) {
            char type = (char) buf.get();
            int len = buf.getInt();
            byte[] payload = new byte[Math.max(0, len - 4)];
            buf.get(payload);
            msgs.add(new WireMessage(type, payload));
        }
        return msgs;
    }

    private static List<String> tagsOf(List<WireMessage> msgs) {
        List<String> tags = new ArrayList<>();
        for (WireMessage m : msgs) {
            if (m.type() == 'C') tags.add(tagOf(m));
        }
        return tags;
    }

    private static String tagOf(WireMessage m) {
        // CommandComplete payload is a null-terminated tag
        byte[] p = m.payload();
        StringBuilder sb = new StringBuilder();
        for (byte b : p) {
            if (b == 0) break;
            sb.append((char) b);
        }
        return sb.toString();
    }

    private static int indexOfTag(List<WireMessage> msgs, String tag) {
        for (int i = 0; i < msgs.size(); i++) {
            if (msgs.get(i).type() == 'C' && tagOf(msgs.get(i)).equals(tag)) return i;
        }
        return -1;
    }

    private static List<String> namesOf(List<WireMessage> msgs, char type) {
        List<String> names = new ArrayList<>();
        for (WireMessage m : msgs) {
            if (m.type() != type) continue;
            byte[] p = m.payload();
            StringBuilder sb = new StringBuilder();
            for (byte b : p) {
                if (b == 0) break;
                sb.append((char) b);
            }
            names.add(sb.toString());
        }
        return names;
    }

    private static byte[] dataRowPayload(List<WireMessage> msgs) {
        return msgs.stream().filter(m -> m.type() == 'D').findFirst().orElseThrow().payload();
    }

    private static void putInt(byte[] out, int pos, int value) {
        out[pos] = (byte) (value >>> 24);
        out[pos + 1] = (byte) (value >>> 16);
        out[pos + 2] = (byte) (value >>> 8);
        out[pos + 3] = (byte) value;
    }

    private static void putInt(ByteArrayOutputStream out, int value) {
        out.writeBytes(new byte[]{(byte) (value >>> 24), (byte) (value >>> 16),
                (byte) (value >>> 8), (byte) value});
    }

    private static void putShort(ByteArrayOutputStream out, int value) {
        out.writeBytes(new byte[]{(byte) (value >>> 8), (byte) value});
    }
}
