package ssg.mdb.sql.integration;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal PostgreSQL wire protocol v3 client for use in integration tests.
 * <p>
 * This class speaks PG wire v3 over a raw TCP socket, avoiding any JDBC
 * dependency in the test suite. It is intentionally simple — just enough
 * to verify server behaviour.
 */
class MinimalPgClient implements AutoCloseable {

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    /** Parsed result of a RowDescription + DataRows response. */
    record QueryResult(List<String> columns, List<List<String>> rows, String commandTag) {}

    MinimalPgClient(String host, int port) throws IOException {
        socket = new Socket(host, port);
        socket.setTcpNoDelay(true);
        in  = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
    }

    /**
     * Performs the PG startup handshake (SSL denial + startup message + auth)
     * and returns when ReadyForQuery is received.
     */
    void connect() throws IOException {
        // 1. SSL request
        ByteBuffer ssl = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        ssl.putInt(8);
        ssl.putInt(80877103); // SSL magic
        out.write(ssl.array());
        out.flush();
        int sslReply = in.read(); // 'N' = not supported
        if (sslReply != 'N') {
            throw new IOException("Unexpected SSL response: " + (char) sslReply);
        }

        // 2. Startup message: protocol 3.0 + user=test + database=test
        byte[] userParam   = param("user", "test");
        byte[] dbParam     = param("database", "test");
        byte[] terminator  = new byte[]{0};
        int payloadLen = 4 + userParam.length + dbParam.length + terminator.length;
        int totalLen = 4 + payloadLen; // includes the 4-byte length field itself

        ByteBuffer startup = ByteBuffer.allocate(totalLen).order(ByteOrder.BIG_ENDIAN);
        startup.putInt(totalLen);
        startup.putInt(196608); // version 3.0
        startup.put(userParam);
        startup.put(dbParam);
        startup.put(terminator);
        out.write(startup.array());
        out.flush();

        // 3. Read until ReadyForQuery
        readUntilReady();
    }

    /**
     * Sends a simple query and returns the result.
     * Blocks until ReadyForQuery is received.
     */
    QueryResult query(String sql) throws IOException {
        byte[] sqlBytes = (sql + '\0').getBytes(StandardCharsets.UTF_8);
        out.writeByte('Q');
        out.writeInt(4 + sqlBytes.length);
        out.write(sqlBytes);
        out.flush();
        return readQueryResponse();
    }

    /**
     * Reads backend messages until ReadyForQuery ('Z') is seen.
     * Returns the last command tag received (or empty string).
     */
    private void readUntilReady() throws IOException {
        while (true) {
            int type = in.read();
            if (type == -1) throw new IOException("Connection closed unexpectedly");
            int len = in.readInt();
            byte[] body = new byte[len - 4];
            in.readFully(body);
            if (type == 'Z') return; // ReadyForQuery
            if (type == 'E') {
                String msg = parseErrorMessage(body);
                throw new IOException("Backend error: " + msg);
            }
        }
    }

    /** Full query response reader — collects RowDescription + DataRows + CommandComplete. */
    private QueryResult readQueryResponse() throws IOException {
        List<String> columns = new ArrayList<>();
        List<List<String>> rows = new ArrayList<>();
        String commandTag = "";

        while (true) {
            int type = in.read();
            if (type == -1) throw new IOException("Connection closed unexpectedly");
            int len = in.readInt();
            byte[] body = new byte[len - 4];
            in.readFully(body);

            switch (type) {
                case 'T' -> columns = parseRowDescription(body);
                case 'D' -> rows.add(parseDataRow(body));
                case 'C' -> commandTag = nullTerminated(body, 0);
                case 'Z' -> { return new QueryResult(columns, rows, commandTag); }
                case 'E' -> {
                    String msg = parseErrorMessage(body);
                    // drain until ReadyForQuery
                    readUntilReady();
                    throw new IOException("Query error: " + msg);
                }
                case 'I' -> {} // EmptyQueryResponse
                case 'n' -> {} // NoData
                case '1' -> {} // ParseComplete
                case '2' -> {} // BindComplete
                case '3' -> {} // CloseComplete
                default  -> {} // ignore unknowns
            }
        }
    }

    private List<String> parseRowDescription(byte[] body) {
        List<String> cols = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(body).order(ByteOrder.BIG_ENDIAN);
        int fieldCount = buf.getShort() & 0xFFFF;
        for (int i = 0; i < fieldCount; i++) {
            // name (null-terminated)
            StringBuilder sb = new StringBuilder();
            byte b;
            while ((b = buf.get()) != 0) sb.append((char) b);
            cols.add(sb.toString());
            // skip tableOid(4) + attrNum(2) + typeOid(4) + typeSize(2) + typeMod(4) + format(2) = 18 bytes
            buf.position(buf.position() + 18);
        }
        return cols;
    }

    private List<String> parseDataRow(byte[] body) {
        List<String> values = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(body).order(ByteOrder.BIG_ENDIAN);
        int colCount = buf.getShort() & 0xFFFF;
        for (int i = 0; i < colCount; i++) {
            int valueLen = buf.getInt();
            if (valueLen == -1) {
                values.add(null); // NULL
            } else {
                byte[] valBytes = new byte[valueLen];
                buf.get(valBytes);
                values.add(new String(valBytes, StandardCharsets.UTF_8));
            }
        }
        return values;
    }

    private String parseErrorMessage(byte[] body) {
        // body is a sequence of field type + null-terminated string pairs, ending with \0
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < body.length && body[i] != 0) {
            char fieldType = (char) body[i++];
            int start = i;
            while (i < body.length && body[i] != 0) i++;
            String value = new String(body, start, i - start, StandardCharsets.UTF_8);
            i++; // skip null terminator
            if (fieldType == 'M') sb.append(value);
        }
        return sb.toString();
    }

    private static String nullTerminated(byte[] buf, int offset) {
        int end = offset;
        while (end < buf.length && buf[end] != 0) end++;
        return new String(buf, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static byte[] param(String key, String value) {
        return (key + '\0' + value + '\0').getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public void close() throws IOException {
        try {
            out.writeByte('X');
            out.writeInt(4);
            out.flush();
        } catch (IOException ignored) {}
        socket.close();
    }
}
