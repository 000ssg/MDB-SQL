package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.core.FragmentRegistry;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.tx.TransactionManagerImpl;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dbms.transaction.IsolationLevel;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;

/**
 * Tests for {@link SqlTransaction} — commit, rollback, savepoints.
 *
 * <p>These tests exercise the transaction lifecycle through {@link MdbSqlDatabase}
 * rather than instantiating {@link SqlTransaction} directly, because the MDB
 * {@link ssg.mdb.tx.TransactionManager} is needed, which is created inside the factory.</p>
 *
 * <p>Note: {@link ssg.mdb.server.InMemoryFragmentStore} does not persist between
 * transactions (it is volatile), so we test primarily that the transaction API
 * does not throw exceptions and that PEX-level isolation semantics are respected.</p>
 */
class SqlTransactionTest {

    @TempDir
    Path tempDir;

    private MdbSqlDatabase db;
    private MdbDialectDatabase dialectDb;

    @BeforeEach
    void setup() {
        FragmentStore fs = new InMemoryFragmentStore();
        TableDescriptorStore ds = new FileTableDescriptorStore(tempDir);
        TransactionManagerImpl txMgr = new TransactionManagerImpl(fs, new FragmentRegistry());
        txMgr.setTableDescriptorStore(ds);
        dialectDb = DialectEngineFactory.oltp(
                fs, ds, txMgr, tempDir, "public", DialectDatabase.DialectType.POSTGRESQL);
        db = dialectDb.mdbDatabase();
    }

    // -------------------------------------------------------------------------
    // beginTransaction returns non-null SqlTransaction
    // -------------------------------------------------------------------------

    @Test
    void beginTransaction_returnsTransaction() {
        SqlTransaction tx = db.beginTransaction(IsolationLevel.READ_COMMITTED);
        assertThat(tx).isNotNull();
        assertThat(tx.isolationLevel()).isEqualTo(IsolationLevel.READ_COMMITTED);
        assertThat(tx.sessionId()).isNotNull().isNotEmpty();
    }

    @Test
    void beginTransaction_defaultIsolationLevel() {
        SqlTransaction tx = dialectDb.beginTransaction();
        assertThat(tx.isolationLevel()).isEqualTo(IsolationLevel.READ_COMMITTED);
    }

    // -------------------------------------------------------------------------
    // commit does not throw
    // -------------------------------------------------------------------------

    @Test
    void commit_doesNotThrow() {
        dialectDb.execute("CREATE TABLE tx_commit (id INTEGER NOT NULL, v VARCHAR(50))");
        dialectDb.execute("INSERT INTO tx_commit (id, v) VALUES (1, 'before_commit')");

        SqlTransaction tx = dialectDb.beginTransaction();
        assertThatCode(tx::commit).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------------------
    // rollback does not throw
    // -------------------------------------------------------------------------

    @Test
    void rollback_doesNotThrow() {
        dialectDb.execute("CREATE TABLE tx_rollback (id INTEGER NOT NULL)");

        SqlTransaction tx = dialectDb.beginTransaction();
        assertThatCode(tx::rollback).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------------------
    // savepoint and rollbackToSavepoint do not throw
    // -------------------------------------------------------------------------

    @Test
    void savepoint_andRollbackToSavepoint_doNotThrow() {
        dialectDb.execute("CREATE TABLE tx_sp (id INTEGER NOT NULL)");
        dialectDb.execute("INSERT INTO tx_sp (id) VALUES (1)");

        SqlTransaction tx = dialectDb.beginTransaction();
        assertThatCode(() -> tx.savepoint("sp1")).doesNotThrowAnyException();
        assertThatCode(() -> tx.rollbackToSavepoint("sp1")).doesNotThrowAnyException();
        assertThatCode(tx::rollback).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------------------
    // snapshot() returns non-null string
    // -------------------------------------------------------------------------

    @Test
    void snapshot_returnsNonNull() {
        SqlTransaction tx = db.beginTransaction(IsolationLevel.READ_COMMITTED);
        assertThat(tx.snapshot()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // mdbTransaction() returns non-null
    // -------------------------------------------------------------------------

    @Test
    void mdbTransaction_returnsNonNull() {
        SqlTransaction tx = db.beginTransaction(IsolationLevel.READ_COMMITTED);
        assertThat(tx.mdbTransaction()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // Multiple concurrent transactions have different session IDs
    // -------------------------------------------------------------------------

    @Test
    void multipleTransactions_haveDifferentSessionIds() {
        SqlTransaction tx1 = db.beginTransaction(IsolationLevel.READ_COMMITTED);
        SqlTransaction tx2 = db.beginTransaction(IsolationLevel.READ_COMMITTED);

        assertThat(tx1.sessionId()).isNotEqualTo(tx2.sessionId());

        assertThatCode(tx1::rollback).doesNotThrowAnyException();
        assertThatCode(tx2::rollback).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------------------
    // Data persists after a successful transaction
    // -------------------------------------------------------------------------

    @Test
    void dataVisibleAfterCommit() {
        dialectDb.execute("CREATE TABLE after_commit (id INTEGER NOT NULL, name VARCHAR(50))");

        SqlTransaction tx = dialectDb.beginTransaction();
        dialectDb.execute("INSERT INTO after_commit (id, name) VALUES (100, 'persistent')");
        assertThatCode(tx::commit).doesNotThrowAnyException();

        Result<Object> r = dialectDb.execute("SELECT * FROM after_commit WHERE id = 100");
        assertThat(r.isSuccess()).isTrue();
        QueryResult qr = (QueryResult) r.value();
        assertThat(qr.rows()).hasSize(1);
    }
}
