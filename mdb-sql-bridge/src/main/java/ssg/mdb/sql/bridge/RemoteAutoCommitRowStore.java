package ssg.mdb.sql.bridge;

import ssg.mdb.api.FragmentSearchRequest;
import ssg.mdb.api.MdbException;
import ssg.mdb.distributed.api.RemoteCommitException;
import ssg.mdb.sql.api.RowScanResult;
import ssg.mdb.sql.api.RowStore;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A {@link RowStore} decorator for REMOTE distributed SQL nodes.
 *
 * <p>Wraps a delegate {@link RowStore} (backed by {@link TxAwareRemoteFragmentStore})
 * and implements auto-commit: before each write operation a tx snapshot is activated,
 * writes are captured in the private tx dir, and immediately after the operation
 * completes a {@link TxAwareRemoteFragmentStore#commitDelta} is called to push the
 * delta to master.
 *
 * <p>This gives correct remote→master propagation for SQL sessions that do not use
 * explicit {@code BEGIN}/{@code COMMIT} (the common case in simple query mode).
 */
final class RemoteAutoCommitRowStore implements RowStore {

    private final RowStore delegate;
    private final TxAwareRemoteFragmentStore remoteStore;

    RemoteAutoCommitRowStore(RowStore delegate, TxAwareRemoteFragmentStore remoteStore) {
        this.delegate = delegate;
        this.remoteStore = remoteStore;
    }

    @Override
    public long insertRow(String snapshot, String ns, String table, Object[] values)
            throws MdbException {
        String txSnap = newTxSnapshot();
        remoteStore.setActiveTxSnapshot(txSnap);
        try {
            long rowId = delegate.insertRow(snapshot, ns, table, values);
            flushToMaster(txSnap);
            return rowId;
        } finally {
            remoteStore.setActiveTxSnapshot(null);
        }
    }

    @Override
    public Object[] readRow(String snapshot, String ns, String table, long rowId)
            throws MdbException {
        return delegate.readRow(snapshot, ns, table, rowId);
    }

    @Override
    public void updateRow(String snapshot, String ns, String table, long rowId, Object[] values)
            throws MdbException {
        String txSnap = newTxSnapshot();
        remoteStore.setActiveTxSnapshot(txSnap);
        try {
            delegate.updateRow(snapshot, ns, table, rowId, values);
            flushToMaster(txSnap);
        } finally {
            remoteStore.setActiveTxSnapshot(null);
        }
    }

    @Override
    public void deleteRow(String snapshot, String ns, String table, long rowId)
            throws MdbException {
        String txSnap = newTxSnapshot();
        remoteStore.setActiveTxSnapshot(txSnap);
        try {
            delegate.deleteRow(snapshot, ns, table, rowId);
            flushToMaster(txSnap);
        } finally {
            remoteStore.setActiveTxSnapshot(null);
        }
    }

    @Override
    public RowScanResult scanRows(String snapshot, String ns, String table)
            throws MdbException {
        return delegate.scanRows(snapshot, ns, table);
    }

    @Override
    public RowScanResult findRows(FragmentSearchRequest req) throws MdbException {
        return delegate.findRows(req);
    }

    private static String newTxSnapshot() {
        return "_tx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_v0";
    }

    private void flushToMaster(String txSnap) throws MdbException {
        try {
            remoteStore.commitDelta(txSnap, "_live");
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
}
