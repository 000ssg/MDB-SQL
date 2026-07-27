package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.distributed.api.RemoteCommitException;
import ssg.mdb.tx.Transaction;
import ssg.mdb.tx.TransactionManager;
import ssg.mdb.tx.TransactionManagerImpl;

/**
 * TransactionManager for REMOTE distributed nodes.
 *
 * <p>Wraps {@link TransactionManagerImpl} for begin/beginNested/rollback, but
 * intercepts begin/commit/rollback to coordinate with
 * {@link TxAwareRemoteFragmentStore}:
 * <ul>
 *   <li>On {@link #begin}: activates the tx snapshot on the thread-local store so
 *       subsequent writes go to the private tx dir.</li>
 *   <li>On {@link #commit}: clears the active tx snapshot, then calls
 *       {@link TxAwareRemoteFragmentStore#commitDelta} to push the delta to master.</li>
 *   <li>On {@link #rollback}: clears the active tx snapshot and delegates to the
 *       underlying manager's rollback (which deletes the tx dir).</li>
 * </ul>
 *
 * <p>Any {@link RemoteCommitException} is translated into an {@link MdbException}.
 */
final class RemoteTransactionManager implements TransactionManager {

    private final TransactionManagerImpl delegate;
    private final TxAwareRemoteFragmentStore remoteStore;

    RemoteTransactionManager(TransactionManagerImpl delegate,
                             TxAwareRemoteFragmentStore remoteStore) {
        this.delegate = delegate;
        this.remoteStore = remoteStore;
    }

    @Override
    public Transaction begin(String baseSnapshot) throws MdbException {
        Transaction tx = delegate.begin(baseSnapshot);
        // Activate this tx's snapshot so subsequent saves go to the tx dir
        remoteStore.setActiveTxSnapshot(tx.txSnapshot());
        return tx;
    }

    @Override
    public Transaction beginNested(Transaction parent) throws MdbException {
        Transaction tx = delegate.beginNested(parent);
        remoteStore.setActiveTxSnapshot(tx.txSnapshot());
        return tx;
    }

    /**
     * Commits by pushing the buffered tx delta to master, then clears the tx snapshot.
     */
    @Override
    public void commit(Transaction tx, String targetSnapshot) throws MdbException {
        // Clear the active tx snapshot so new saves go back to live
        remoteStore.setActiveTxSnapshot(null);

        String effectiveTarget = (targetSnapshot == null || targetSnapshot.isBlank())
                ? "_live" : targetSnapshot;
        try {
            remoteStore.commitDelta(tx.txSnapshot(), effectiveTarget);
        } catch (RemoteCommitException e) {
            if (e.result() != null && e.result().conflictFragmentId() >= 0) {
                throw new MdbException(
                        "Distributed commit conflict on fragment "
                        + e.result().conflictFragmentId()
                        + " — retry the transaction", e);
            }
            throw new MdbException(
                    "Distributed commit failed [remote→master]: " + e.getMessage(), e);
        }
    }

    @Override
    public void rollback(Transaction tx) throws MdbException {
        remoteStore.setActiveTxSnapshot(null);
        delegate.rollback(tx);
    }
}
