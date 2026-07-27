package ssg.mdb.sql.bridge;

import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.streaming.engine.StreamSimulator;

/**
 * Wraps a {@link StreamSimulator} and an {@link MdbSqlDatabase} to provide streaming
 * SQL capabilities over MDB-backed storage.
 *
 * <p>Streaming queries and stream definitions are handled by the {@link StreamSimulator}.
 * Batch / OLTP queries on persisted data are routed through the {@link MdbSqlDatabase}.</p>
 */
public class StreamingMdbDatabase implements AutoCloseable {

    private final MdbSqlDatabase mdbDb;
    private final StreamSimulator streamSimulator;

    public StreamingMdbDatabase(MdbSqlDatabase mdbDb) {
        this.mdbDb = mdbDb;
        this.streamSimulator = new StreamSimulator();
    }

    /**
     * Execute a streaming SQL statement (CREATE STREAM, INSERT INTO STREAM, SELECT … FROM STREAM …).
     */
    public Result<QueryResult> executeStreaming(String sql) {
        return streamSimulator.executeQuery(sql);
    }

    /**
     * Execute plain SQL against the MDB-backed store.
     */
    public Result<Object> execute(String sql) {
        return mdbDb.execute(sql);
    }

    /** Returns the underlying MDB-backed SQL database. */
    public MdbSqlDatabase mdbDatabase() { return mdbDb; }

    /** Returns the streaming engine. */
    public StreamSimulator streamSimulator() { return streamSimulator; }

    @Override
    public void close() {
        mdbDb.close();
    }
}
