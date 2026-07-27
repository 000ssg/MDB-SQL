package ssg.mdb.sql.bridge;

/**
 * Aggregates all three engine flavours (OLTP with dialect, OLAP, and streaming)
 * for a given MDB database.  Returned by
 * {@link DialectEngineFactory#mixed(ssg.mdb.core.DatabaseImpl, String, String, String,
 * ssg.pex.sql.dialects.DialectDatabase.DialectType)}.
 *
 * <p>All three engines share the same physical MDB store but operate over separate
 * namespaces so that streaming events, analytical aggregates, and transactional rows
 * can be partitioned without interference.</p>
 */
public record MdbEngineSet(
        MdbDialectDatabase oltp,
        OlapMdbDatabase olap,
        StreamingMdbDatabase streaming
) implements AutoCloseable {

    @Override
    public void close() {
        RuntimeException first = null;
        for (AutoCloseable c : new AutoCloseable[]{oltp, olap, streaming}) {
            if (c != null) {
                try {
                    c.close();
                } catch (Exception e) {
                    if (first == null) first = new RuntimeException("Error closing engine set", e);
                    else first.addSuppressed(e);
                }
            }
        }
        if (first != null) throw first;
    }
}
