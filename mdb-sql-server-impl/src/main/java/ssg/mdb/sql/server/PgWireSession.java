package ssg.mdb.sql.server;

import ssg.legoflow.service.channel.DataChannel;
import ssg.mdb.sql.bridge.MdbSqlDatabase;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.Row;
import ssg.pex.sql.dbms.result.DmlResult;
import ssg.pex.sql.dbms.result.QueryResult;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Implements PostgreSQL wire protocol v3 for a single client connection.
 * <p>
 * Accepts a {@link DataChannel} as the I/O abstraction so the session is
 * independent of the underlying transport (blocking socket, lego-flow NIO, etc.).
 * When the channel is a {@link SocketDataChannel}, {@link Channels#newInputStream}
 * and {@link Channels#newOutputStream} are used for efficient stream bridging.
 * For other {@link DataChannel} implementations, a {@link ByteBuffer}-backed
 * adapter is used automatically.
 */
public class PgWireSession implements Runnable {

    private static final Logger LOG = Logger.getLogger(PgWireSession.class.getName());

    // Protocol version 3.0 = (3 << 16) | 0
    private static final int PROTOCOL_VERSION_3 = 196608;

    // Startup packets are short (key=value\0 params); real PG caps them at 8 KiB.
    private static final int MAX_STARTUP_LENGTH = 8192;
    // Cap for framed in-session messages (real PG: FLEXIBLE_MESSAGE_LENGTH).
    // The declared length is client-controlled — never allocate from it unchecked.
    private static final int MAX_MESSAGE_PAYLOAD = 10 * 1024 * 1024;

    // Transaction states
    private enum TxState { IDLE, IN_TRANSACTION, FAILED }

    private final DataChannel channel;
    private final MdbSqlServerConfig config;
    private DataInputStream in;
    private DataOutputStream out;
    private TxState txState = TxState.IDLE;
    private MdbSqlDatabase sqlDatabase;
    private MdbDialectDatabase dialectDatabase;

    // Extended query protocol state
    private String parsedQuery = null;
    private List<String> parsedParamTypes = new ArrayList<>();
    /** Accumulated parameter arrays for batch INSERT via executeBatch. */
    private final List<Object[]> batchParams = new ArrayList<>();
    /** Whether the current pipeline contains only INSERT-style executes with parameters. */
    private boolean inBatchPipeline = false;

    /**
     * Constructs a session backed by the given {@link DataChannel}.
     *
     * @param channel the connected data channel; ownership is transferred to this session
     * @param config  server configuration
     */
    public PgWireSession(DataChannel channel, MdbSqlServerConfig config) {
        this.channel = channel;
        this.config = config;
    }

    @Override
    public void run() {
        try {
            // Obtain stream views from the DataChannel
            InputStream rawIn;
            OutputStream rawOut;
            if (channel instanceof SocketDataChannel sdc) {
                // Fast path: delegate to NIO Channels utility for blocking SocketChannel
                rawIn  = Channels.newInputStream(sdc.channel());
                rawOut = Channels.newOutputStream(sdc.channel());
            } else {
                // Generic path: ByteBuffer-backed adapters
                rawIn  = new DataChannelInputStream(channel);
                rawOut = new DataChannelOutputStream(channel);
            }
            in  = new DataInputStream(rawIn);
            out = new DataOutputStream(rawOut);

            // Build the SQL engine for this session
            dialectDatabase = DialectEngineFactory.oltp(
                    config.fragmentStore(), config.descriptorStore(),
                    config.txManager(), config.basePath(),
                    config.defaultNamespace(), config.defaultDialect());
            sqlDatabase = dialectDatabase.mdbDatabase();

            // A failed startup (unsupported version / bad length) ends the
            // session — real PG replies an error and closes the connection.
            if (handleStartup()) {
                messageLoop();
            }
        } catch (IOException e) {
            if (channel.isOpen()) {
                LOG.log(Level.WARNING, "Session error", e);
            }
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Unexpected session error", e);
        } finally {
            if (dialectDatabase != null) {
                try { dialectDatabase.close(); } catch (Exception ignored) {}
            }
            try { channel.close(); } catch (IOException ignored) {}
        }
    }

    // -------------------------------------------------------------------------
    // Startup phase
    // -------------------------------------------------------------------------

    /**
     * @return true if the startup handshake succeeded and the session may
     *         enter the message loop; false if the session must terminate
     *         (an error response has been sent)
     */
    private boolean handleStartup() throws IOException {
        int length = in.readInt();          // total message length (includes itself)
        int version = in.readInt();

        if (version == 80877103) {
            // SSLRequest - deny
            out.writeByte('N');
            out.flush();
            // read the real startup
            length = in.readInt();
            version = in.readInt();
        }

        if (length < 8 || length > MAX_STARTUP_LENGTH) {
            // Declared length is untrusted — do NOT try to consume it.
            sendErrorResponse("08P01", "Invalid startup packet length: " + length);
            out.flush();
            return false;
        }

        // Read startup parameters (key=value\0 pairs, terminated by \0).
        // ALWAYS consumed — even on an unsupported version — so the stream
        // stays aligned (a leftover payload would be misread as messages).
        int payloadLen = length - 8; // already consumed 4+4
        byte[] payload = new byte[payloadLen];
        in.readFully(payload);
        // parameters are null-terminated strings; we don't need them for trust auth

        if (version != PROTOCOL_VERSION_3) {
            sendErrorResponse("08P01", "Unsupported protocol version: " + version);
            out.flush();
            return false;
        }

        // Authentication OK
        sendAuthOk();

        // Send some parameter statuses
        sendParameterStatus("server_version", "14.0");
        sendParameterStatus("client_encoding", "UTF8");
        sendParameterStatus("server_encoding", "UTF8");
        sendParameterStatus("DateStyle", "ISO, MDY");
        sendParameterStatus("TimeZone", "UTC");
        sendParameterStatus("integer_datetimes", "on");
        sendParameterStatus("standard_conforming_strings", "on");

        // BackendKeyData (pid=1, secret=0) - optional but some clients want it
        sendBackendKeyData(1, 0);

        sendReadyForQuery();
        out.flush();
        return true;
    }

    // -------------------------------------------------------------------------
    // Main message loop
    // -------------------------------------------------------------------------

    private void messageLoop() throws IOException {
        while (true) {
            int msgType = in.read();
            if (msgType == -1) break; // connection closed

            int msgLen = in.readInt(); // includes itself
            int payloadLen = msgLen - 4;
            if (payloadLen < 0 || payloadLen > MAX_MESSAGE_PAYLOAD) {
                // Malformed frame (misaligned stream or hostile client) — the
                // stream is desynchronized; terminate instead of allocating
                // from an untrusted length or reading past the script.
                LOG.warning("Malformed message length " + msgLen + " - terminating session");
                sendErrorResponse("08P01", "Malformed message length: " + msgLen);
                out.flush();
                return;
            }
            byte[] payload = new byte[payloadLen];
            if (payloadLen > 0) in.readFully(payload);

            switch ((char) msgType) {
                case 'Q' -> handleSimpleQuery(payload);
                case 'P' -> handleParse(payload);
                case 'B' -> handleBind(payload);
                case 'D' -> handleDescribe(payload);
                case 'E' -> handleExecute(payload);
                case 'S' -> handleSync();
                case 'H' -> { out.flush(); } // Flush
                case 'X' -> { return; } // Terminate
                case 'C' -> handleClose(payload);
                default -> {
                    LOG.warning("Unknown message type: " + (char) msgType);
                    sendErrorResponse("08P01", "Unknown message type: " + (char) msgType);
                    sendReadyForQuery();
                    out.flush();
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Simple query protocol
    // -------------------------------------------------------------------------

    private void handleSimpleQuery(byte[] payload) throws IOException {
        String query = nullTerminatedString(payload, 0);
        String trimmed = query.trim();

        try {
            if (isTransactionCommand(trimmed)) {
                handleTransactionCommand(trimmed);
            } else {
                Result<Object> result = sqlDatabase.execute(query);
                if (result.isSuccess() && result.value() instanceof QueryResult qr) {
                    sendRowDescription(qr.columnNames());
                    for (Row row : qr.rows()) {
                        sendDataRow(row, qr.columnNames().size());
                    }
                    sendCommandComplete(buildCommandTag(trimmed, qr.rows().size()));
                } else if (result.isSuccess()) {
                    sendCommandComplete(buildCommandTag(trimmed, affectedRows(result)));
                } else {
                    sendErrorResponse("42000", result.error().message());
                }
            }
        } catch (Exception e) {
            txState = TxState.FAILED;
            sendErrorResponse("XX000", e.getMessage() != null ? e.getMessage() : e.getClass().getName());
        }

        sendReadyForQuery();
        out.flush();
    }

    /** Row count for a DML CommandComplete tag (0 for non-DML results). */
    private static int affectedRows(Result<Object> result) {
        return result.value() instanceof DmlResult dml ? dml.affectedRows() : 0;
    }

    // -------------------------------------------------------------------------
    // Extended query protocol
    // -------------------------------------------------------------------------

    private void handleParse(byte[] payload) throws IOException {
        int pos = 0;
        String stmtName = nullTerminatedString(payload, pos);
        pos += stmtName.length() + 1;
        String query = nullTerminatedString(payload, pos);
        pos += query.length() + 1;
        // skip param type OIDs
        parsedQuery = query;
        parsedParamTypes.clear();
        // ParseComplete
        sendMessage('1', new byte[0]);
    }

    private void handleBind(byte[] payload) throws IOException {
        // Parse parameter values from Bind message if the current prepared statement is an INSERT
        if (parsedQuery != null && parsedQuery.trim().toUpperCase().startsWith("INSERT")) {
            Object[] params = parseBindParams(payload);
            if (params != null && params.length > 0) {
                batchParams.add(params);
                inBatchPipeline = true;
            }
        }
        // BindComplete
        sendMessage('2', new byte[0]);
    }

    /**
     * Parses parameter values from a Bind message payload.
     * Format: portal(str) + stmt(str) + numFormatCodes(short) + formatCodes + numParams(short) + param values.
     */
    private Object[] parseBindParams(byte[] payload) {
        try {
            int pos = 0;
            // Skip portal name
            while (pos < payload.length && payload[pos] != 0) pos++;
            pos++; // skip null terminator
            // Skip statement name
            while (pos < payload.length && payload[pos] != 0) pos++;
            pos++; // skip null terminator
            // Skip format codes
            if (pos + 2 > payload.length) return null;
            int numFormats = ((payload[pos] & 0xFF) << 8) | (payload[pos + 1] & 0xFF);
            pos += 2 + numFormats * 2;
            // Read parameter count
            if (pos + 2 > payload.length) return null;
            int numParams = ((payload[pos] & 0xFF) << 8) | (payload[pos + 1] & 0xFF);
            pos += 2;
            Object[] params = new Object[numParams];
            for (int i = 0; i < numParams; i++) {
                if (pos + 4 > payload.length) break;
                int len = (payload[pos] << 24) | ((payload[pos + 1] & 0xFF) << 16)
                        | ((payload[pos + 2] & 0xFF) << 8) | (payload[pos + 3] & 0xFF);
                pos += 4;
                if (len == -1) {
                    params[i] = null;
                } else {
                    byte[] valBytes = new byte[len];
                    System.arraycopy(payload, pos, valBytes, 0, Math.min(len, payload.length - pos));
                    pos += len;
                    params[i] = new String(valBytes, java.nio.charset.StandardCharsets.UTF_8);
                }
            }
            return params;
        } catch (Exception e) {
            return null;
        }
    }

    private void handleDescribe(byte[] payload) throws IOException {
        char type = (char) payload[0];
        // For simplicity, send NoData if we can't describe without executing
        // A real implementation would parse the query to get columns
        sendMessage('n', new byte[0]); // NoData
    }

    private void handleExecute(byte[] payload) throws IOException {
        if (parsedQuery == null) {
            sendErrorResponse("26000", "No prepared statement");
            return;
        }
        String query = parsedQuery;
        String trimmed = query.trim();
        try {
            if (isTransactionCommand(trimmed)) {
                handleTransactionCommand(trimmed);
            } else {
                Result<Object> result = sqlDatabase.execute(query);
                if (result.isSuccess() && result.value() instanceof QueryResult qr) {
                    for (Row row : qr.rows()) {
                        sendDataRow(row, qr.columnNames().size());
                    }
                    sendCommandComplete(buildCommandTag(trimmed, qr.rows().size()));
                } else if (result.isSuccess()) {
                    sendCommandComplete(buildCommandTag(trimmed, affectedRows(result)));
                } else {
                    sendErrorResponse("42000", result.error().message());
                }
            }
        } catch (Exception e) {
            txState = TxState.FAILED;
            sendErrorResponse("XX000", e.getMessage() != null ? e.getMessage() : e.getClass().getName());
        }
    }

    private void handleSync() throws IOException {
        // Flush any accumulated batch INSERT params via executeBatch
        if (inBatchPipeline && !batchParams.isEmpty() && parsedQuery != null) {
            try {
                int total = sqlDatabase.executeBatch(parsedQuery, batchParams.stream());
                sendCommandComplete("INSERT 0 " + total);
            } catch (Exception e) {
                txState = TxState.FAILED;
                sendErrorResponse("XX000", e.getMessage() != null ? e.getMessage() : e.getClass().getName());
            }
            batchParams.clear();
            inBatchPipeline = false;
        }
        sendReadyForQuery();
        out.flush();
    }

    private void handleClose(byte[] payload) throws IOException {
        // CloseComplete
        sendMessage('3', new byte[0]);
    }

    // -------------------------------------------------------------------------
    // Transaction helpers
    // -------------------------------------------------------------------------

    private boolean isTransactionCommand(String sql) {
        String upper = sql.toUpperCase();
        return upper.equals("BEGIN") || upper.equals("START TRANSACTION")
                || upper.equals("COMMIT") || upper.equals("END")
                || upper.equals("ROLLBACK") || upper.startsWith("ROLLBACK TO")
                || upper.startsWith("SAVEPOINT") || upper.startsWith("RELEASE");
    }

    private void handleTransactionCommand(String sql) throws IOException {
        String upper = sql.toUpperCase();
        try {
            if (upper.equals("BEGIN") || upper.equals("START TRANSACTION")) {
                txState = TxState.IN_TRANSACTION;
                sendCommandComplete("BEGIN");
            } else if (upper.equals("COMMIT") || upper.equals("END")) {
                txState = TxState.IDLE;
                if (sqlDatabase != null) sqlDatabase.cleanupTempTables();
                sendCommandComplete("COMMIT");
            } else if (upper.startsWith("ROLLBACK")) {
                txState = TxState.IDLE;
                if (sqlDatabase != null) sqlDatabase.cleanupTempTables();
                sendCommandComplete("ROLLBACK");
            } else {
                sendCommandComplete("OK");
            }
        } catch (Exception e) {
            txState = TxState.FAILED;
            sendErrorResponse("XX000", e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Wire protocol message senders
    // -------------------------------------------------------------------------

    private void sendAuthOk() throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(0); // AuthenticationOk
        sendMessage('R', buf.array());
    }

    private void sendParameterStatus(String name, String value) throws IOException {
        byte[] nameBytes = (name + '\0').getBytes(StandardCharsets.UTF_8);
        byte[] valueBytes = (value + '\0').getBytes(StandardCharsets.UTF_8);
        byte[] body = concat(nameBytes, valueBytes);
        sendMessage('S', body);
    }

    private void sendBackendKeyData(int pid, int secret) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(pid);
        buf.putInt(secret);
        sendMessage('K', buf.array());
    }

    private void sendReadyForQuery() throws IOException {
        char status = switch (txState) {
            case IDLE -> 'I';
            case IN_TRANSACTION -> 'T';
            case FAILED -> 'E';
        };
        sendMessage('Z', new byte[]{(byte) status});
    }

    private void sendRowDescription(List<String> columnNames) throws IOException {
        // short fieldCount + per-field: name\0 + tableOid(int) + attrNum(short)
        // + dataTypeOid(int) + dataTypeSize(short) + typeModifier(int) + format(short)
        ByteBuffer buf = ByteBuffer.allocate(4096).order(ByteOrder.BIG_ENDIAN);
        buf.putShort((short) columnNames.size());
        for (String col : columnNames) {
            byte[] nameBytes = (col + '\0').getBytes(StandardCharsets.UTF_8);
            buf = ensureCapacity(buf, nameBytes.length + 18);
            buf.put(nameBytes);
            buf.putInt(0);       // table OID
            buf.putShort((short) 0); // attribute number
            buf.putInt(OID_TEXT()); // data type OID - default TEXT
            buf.putShort((short) -1); // type size (-1 = variable)
            buf.putInt(-1);      // type modifier
            buf.putShort((short) 0); // format code (0 = text)
        }
        sendMessage('T', toArray(buf));
    }

    private void sendDataRow(Row row, int colCount) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(4096).order(ByteOrder.BIG_ENDIAN);
        buf.putShort((short) colCount);
        for (int i = 0; i < colCount; i++) {
            Object val = row.getValue(i);
            if (val == null) {
                buf = ensureCapacity(buf, 4);
                buf.putInt(-1); // NULL
            } else {
                byte[] valBytes = String.valueOf(val).getBytes(StandardCharsets.UTF_8);
                buf = ensureCapacity(buf, 4 + valBytes.length);
                buf.putInt(valBytes.length);
                buf.put(valBytes);
            }
        }
        sendMessage('D', toArray(buf));
    }

    private void sendCommandComplete(String tag) throws IOException {
        byte[] tagBytes = (tag + '\0').getBytes(StandardCharsets.UTF_8);
        sendMessage('C', tagBytes);
    }

    private void sendErrorResponse(String code, String message) throws IOException {
        // Fields: S=ERROR, V=ERROR, C=sqlstate, M=message, terminated by \0
        String severity = "ERROR";
        byte[] body = buildErrorBody(severity, code, message != null ? message : "Unknown error");
        sendMessage('E', body);
    }

    private byte[] buildErrorBody(String severity, String code, String message) {
        List<byte[]> fields = new ArrayList<>();
        fields.add(field('S', severity));
        fields.add(field('V', severity));
        fields.add(field('C', code));
        fields.add(field('M', message));
        fields.add(new byte[]{0}); // terminator

        int total = fields.stream().mapToInt(b -> b.length).sum();
        byte[] result = new byte[total];
        int pos = 0;
        for (byte[] f : fields) {
            System.arraycopy(f, 0, result, pos, f.length);
            pos += f.length;
        }
        return result;
    }

    private byte[] field(char type, String value) {
        byte[] valBytes = (value + '\0').getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[1 + valBytes.length];
        result[0] = (byte) type;
        System.arraycopy(valBytes, 0, result, 1, valBytes.length);
        return result;
    }

    /**
     * Sends a message with the given type byte.
     * Format: type(1) + length(4, includes itself) + payload
     */
    private void sendMessage(char type, byte[] payload) throws IOException {
        out.writeByte((byte) type);
        out.writeInt(4 + payload.length);
        out.write(payload);
    }

    // -------------------------------------------------------------------------
    // DataChannel stream adapters (used when channel is not a SocketDataChannel)
    // -------------------------------------------------------------------------

    /** Minimal {@link InputStream} adapter backed by a {@link DataChannel}. */
    private static final class DataChannelInputStream extends InputStream {
        private final DataChannel ch;
        private final ByteBuffer buf = ByteBuffer.allocate(8192);

        DataChannelInputStream(DataChannel ch) {
            this.ch = ch;
            buf.limit(0); // empty initially
        }

        @Override
        public int read() throws IOException {
            if (!buf.hasRemaining()) {
                buf.clear();
                int n = ch.read(buf);
                if (n == -1) return -1;
                buf.flip();
            }
            return buf.hasRemaining() ? buf.get() & 0xFF : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (!buf.hasRemaining()) {
                buf.clear();
                int n = ch.read(buf);
                if (n == -1) return -1;
                buf.flip();
            }
            int toCopy = Math.min(len, buf.remaining());
            buf.get(b, off, toCopy);
            return toCopy;
        }
    }

    /** Minimal {@link java.io.OutputStream} adapter backed by a {@link DataChannel}. */
    private static final class DataChannelOutputStream extends OutputStream {
        private final DataChannel ch;

        DataChannelOutputStream(DataChannel ch) { this.ch = ch; }

        @Override
        public void write(int b) throws IOException {
            ByteBuffer buf = ByteBuffer.allocate(1);
            buf.put((byte) b);
            buf.flip();
            ch.write(buf);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            ByteBuffer buf = ByteBuffer.wrap(b, off, len);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int OID_TEXT() {
        return PgTypeMapper.OID_TEXT;
    }

    private static String nullTerminatedString(byte[] buf, int offset) {
        int end = offset;
        while (end < buf.length && buf[end] != 0) end++;
        return new String(buf, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = new byte[a.length + b.length];
        System.arraycopy(a, 0, result, 0, a.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    private static ByteBuffer ensureCapacity(ByteBuffer buf, int needed) {
        if (buf.remaining() >= needed) return buf;
        ByteBuffer larger = ByteBuffer.allocate(buf.capacity() * 2 + needed).order(ByteOrder.BIG_ENDIAN);
        buf.flip();
        larger.put(buf);
        return larger;
    }

    private static byte[] toArray(ByteBuffer buf) {
        byte[] arr = new byte[buf.position()];
        buf.flip();
        buf.get(arr);
        return arr;
    }

    private static String buildCommandTag(String sql, int rowCount) {
        String upper = sql.trim().toUpperCase();
        if (upper.startsWith("SELECT") || upper.startsWith("WITH")) {
            return "SELECT " + rowCount;
        } else if (upper.startsWith("INSERT")) {
            return "INSERT 0 " + rowCount;
        } else if (upper.startsWith("UPDATE")) {
            return "UPDATE " + rowCount;
        } else if (upper.startsWith("DELETE")) {
            return "DELETE " + rowCount;
        } else if (upper.startsWith("CREATE")) {
            return "CREATE";
        } else if (upper.startsWith("DROP")) {
            return "DROP";
        } else if (upper.startsWith("ALTER")) {
            return "ALTER";
        }
        return "OK";
    }
}
