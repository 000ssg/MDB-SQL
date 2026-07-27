package ssg.mdb.sql.bridge;

import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dbms.transaction.IsolationLevel;
import ssg.pex.sql.olap.OlapDatabase;

/**
 * Wraps an {@link MdbSqlDatabase} with OLAP query capabilities provided by
 * {@link OlapDatabase} (window functions, CTEs, CUBE/ROLLUP, MERGE, PIVOT).
 */
public class OlapMdbDatabase implements AutoCloseable {

    private final MdbSqlDatabase mdbDb;
    private final OlapDatabase olapDb;

    public OlapMdbDatabase(MdbSqlDatabase mdbDb) {
        this.mdbDb = mdbDb;
        this.olapDb = new OlapDatabase(mdbDb);
    }

    /**
     * Execute a SQL string with OLAP extensions.
     */
    public Result<QueryResult> executeOlap(String sql) {
        return olapDb.executeOlap(sql);
    }

    /**
     * Execute SQL — tries the OLAP parser first (CTE, window, ROLLUP, …),
     * then falls back to the standard engine for plain DML/DDL.
     */
    public Result<Object> execute(String sql) {
        Result<QueryResult> olapResult = olapDb.executeOlap(sql);
        if (olapResult.isSuccess()) return olapResult.map(r -> r);
        return mdbDb.execute(sql);
    }

    /**
     * Begin a coordinated MDB+PEX transaction.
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

    /** Returns the OLAP wrapper database. */
    public OlapDatabase olapDatabase() { return olapDb; }

    @Override
    public void close() {
        mdbDb.close();
    }
}
