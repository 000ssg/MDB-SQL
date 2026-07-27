package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.distributed.api.NodeRole;
import ssg.mdb.distributed.api.RemoteCommitException;
import ssg.mdb.tx.Transaction;
import ssg.mdb.tx.TransactionManager;
import ssg.mdb.tx.TransactionManagerImpl;

/**
 * TransactionManager for distributed MDB nodes.
 *
 * <p>Wraps {@link TransactionManagerImpl} and translates
 * {@link RemoteCommitException} (conflict or master unreachable) into
 * {@link MdbException} so the SQL layer can surface a clean error message
 * to the client.
 *
 * <p>The {@link NodeRole} is used to produce a descriptive error prefix in
 * the exception message — {@code remote→master} for REMOTE nodes and
 * {@code master} for MASTER nodes.
 */
public class DistributedSqlTransactionManager implements TransactionManager {

    private final TransactionManagerImpl delegate;
    private final NodeRole role;

    public DistributedSqlTransactionManager(TransactionManagerImpl delegate, NodeRole role) {
        this.delegate = delegate;
        this.role = role;
    }

    @Override
    public Transaction begin(String baseSnapshot) throws MdbException {
        return delegate.begin(baseSnapshot);
    }

    @Override
    public Transaction beginNested(Transaction parent) throws MdbException {
        return delegate.beginNested(parent);
    }

    @Override
    public void commit(Transaction tx, String targetSnapshot) throws MdbException {
        try {
            delegate.commit(tx, targetSnapshot);
        } catch (RemoteCommitException e) {
            if (e.result() != null && e.result().conflictFragmentId() >= 0) {
                throw new MdbException(
                        "Distributed commit conflict on fragment "
                        + e.result().conflictFragmentId()
                        + " — retry the transaction", e);
            }
            throw new MdbException(
                    "Distributed commit failed ["
                    + (role == NodeRole.REMOTE ? "remote→master" : "master") + "]: "
                    + e.getMessage(), e);
        }
    }

    @Override
    public void rollback(Transaction tx) throws MdbException {
        delegate.rollback(tx);
    }

    /** Returns the role of this node (MASTER or REMOTE). */
    public NodeRole role() {
        return role;
    }
}
