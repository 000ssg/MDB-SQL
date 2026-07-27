package ssg.mdb.sql.bridge;

import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.DmlResult;
import ssg.pex.sql.dbms.transaction.IsolationLevel;
import ssg.pex.sql.dialects.DialectDatabase;

/**
 * Combines an MDB-backed SQL database with a PEX-SQL dialect engine.
 *
 * <p>SQL execution is routed through the {@link DialectDatabase} so that
 * dialect-specific syntax (Oracle, MSSQL, MySQL, PostgreSQL, …) is understood.
 * Transaction management is delegated to the underlying {@link MdbSqlDatabase}
 * so that commits and rollbacks span both MDB and PEX-SQL state.</p>
 */
public class MdbDialectDatabase implements AutoCloseable {

    private final MdbSqlDatabase mdbDb;
    private final DialectDatabase dialectDb;

    public MdbDialectDatabase(MdbSqlDatabase mdbDb, DialectDatabase.DialectType dialect) {
        this.mdbDb = mdbDb;
        this.dialectDb = new DialectDatabase(mdbDb, dialect);
    }

    /**
     * Execute a SQL string through the dialect engine.
     * Table access is resolved through the MDB-backed schema.
     *
     * <p>For {@code INSERT ... ON CONFLICT (cols) DO NOTHING} statements the
     * hash-index early-out check is applied first to avoid a write-then-rollback
     * cycle in MDB storage.  If a conflict is detected the insert is skipped
     * immediately.  If no conflict is detected (or the index is unavailable),
     * execution falls through to the dialect engine as normal.</p>
     */
    public Result<Object> execute(String sql) {
        String trimmed = sql.trim();
        String upper = trimmed.toUpperCase();
        if (upper.startsWith("INSERT") && upper.contains("ON CONFLICT")) {
            Result<Object> earlyOut = mdbDb.tryOnConflictDoNothingEarlyOut(trimmed);
            if (earlyOut != null) {
                return earlyOut; // conflict detected — skip insert
            }
        }
        return dialectDb.execute(sql);
    }

    /**
     * Begin a coordinated MDB+PEX transaction.
     *
     * @param level the desired isolation level
     * @return a {@link SqlTransaction} that commits/rolls back both sides atomically
     */
    public SqlTransaction beginTransaction(IsolationLevel level) {
        return mdbDb.beginTransaction(level);
    }

    /**
     * Begin a transaction with {@link IsolationLevel#READ_COMMITTED} isolation.
     */
    public SqlTransaction beginTransaction() {
        return beginTransaction(IsolationLevel.READ_COMMITTED);
    }

    /** Returns the underlying MDB-backed SQL database. */
    public MdbSqlDatabase mdbDatabase() { return mdbDb; }

    /** Returns the PEX-SQL dialect wrapper. */
    public DialectDatabase dialectDatabase() { return dialectDb; }

    @Override
    public void close() {
        mdbDb.close();
    }
}
