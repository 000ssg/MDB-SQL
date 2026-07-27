package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.tx.Transaction;
import ssg.mdb.tx.TransactionManager;
import ssg.pex.sql.dbms.transaction.IsolationLevel;

/**
 * Unified transaction handle that spans both MDB and PEX-SQL transaction managers.
 *
 * <p>On {@link #commit()}, the PEX transaction is committed first (applying any
 * in-memory change-log); then the MDB transaction is committed (flushing the
 * column-store fragments). On {@link #rollback()}, the reverse order is used.</p>
 */
public class SqlTransaction {

    private final TransactionManager mdbTxManager;
    private final ssg.pex.sql.dbms.transaction.TransactionManager pexTxManager;
    private final Transaction mdbTx;
    private final String sessionId;
    private final IsolationLevel isolationLevel;

    public SqlTransaction(TransactionManager mdbTxManager,
                          ssg.pex.sql.dbms.transaction.TransactionManager pexTxManager,
                          Transaction mdbTx,
                          String sessionId,
                          IsolationLevel isolationLevel) {
        this.mdbTxManager = mdbTxManager;
        this.pexTxManager = pexTxManager;
        this.mdbTx = mdbTx;
        this.sessionId = sessionId;
        this.isolationLevel = isolationLevel;
    }

    /**
     * Commits both the PEX and MDB sides of the transaction.
     * The PEX commit is applied first so that the in-memory schema state is stable
     * before MDB persists its fragments.
     */
    public void commit() throws MdbException {
        pexTxManager.commit(sessionId);
        mdbTxManager.commit(mdbTx, snapshot());
    }

    /**
     * Rolls back both sides. MDB is rolled back first to release fragment locks,
     * then PEX undo log is replayed.
     */
    public void rollback() throws MdbException {
        try {
            mdbTxManager.rollback(mdbTx);
        } finally {
            pexTxManager.rollback(sessionId);
        }
    }

    /**
     * Creates a named savepoint within the PEX transaction.
     * MDB does not have native savepoints, so only the PEX side is recorded.
     */
    public void savepoint(String name) {
        pexTxManager.savepoint(sessionId, name);
    }

    /**
     * Rolls back the PEX transaction to the named savepoint.
     * MDB state cannot be partially rolled back at the fragment level, so callers
     * should avoid issuing MDB-visible mutations between the savepoint and rollback.
     */
    public void rollbackToSavepoint(String name) {
        pexTxManager.rollbackToSavepoint(sessionId, name);
    }

    /** Returns the isolation level chosen when this transaction was started. */
    public IsolationLevel isolationLevel() {
        return isolationLevel;
    }

    /**
     * Returns the MDB snapshot name in use for this transaction.
     * Rows written within this transaction are stored in the transaction's private snapshot.
     */
    public String snapshot() {
        return mdbTx.txSnapshot();
    }

    /** Returns the underlying MDB {@link Transaction}. */
    public Transaction mdbTransaction() {
        return mdbTx;
    }

    /** Returns the session ID used with the PEX transaction manager. */
    public String sessionId() {
        return sessionId;
    }
}
