package ssg.mdb.sql.bridge;

import ssg.mdb.api.Fragment;
import ssg.mdb.api.FragmentId;
import ssg.mdb.api.MdbException;
import ssg.mdb.api.VacuumRequest;
import ssg.mdb.api.VacuumResult;
import ssg.mdb.distributed.api.RemoteCommitException;
import ssg.mdb.distributed.api.RemoteCommitResult;
import ssg.mdb.distributed.core.MasterChannel;
import ssg.mdb.server.FileFragmentStore;

import java.io.IOException;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A {@link FileFragmentStore} variant designed for REMOTE distributed SQL nodes.
 *
 * <p>Intercepts {@link #save} calls and re-routes fragment writes from the live snapshot
 * ({@code ""} or {@code "_live"}) to the current active transaction snapshot, so that all
 * writes during a transaction go to a private tx dir. On {@link #commitDelta}, the delta
 * is pushed to master via {@link MasterChannel}.
 *
 * <h3>Thread safety</h3>
 * The active tx snapshot is stored in a {@link ThreadLocal} so concurrent connections
 * each have their own snapshot scope.
 */
final class TxAwareRemoteFragmentStore extends FileFragmentStore {

    private final MasterChannel masterChannel;
    private final Path basePath;
    private final ThreadLocal<String> activeTxSnapshot = new ThreadLocal<>();

    TxAwareRemoteFragmentStore(Path basePath, MasterChannel masterChannel) {
        super(basePath);
        this.basePath = basePath;
        this.masterChannel = masterChannel;
    }

    /**
     * Set the active tx snapshot for the current thread.
     * All subsequent {@link #save} calls will write to this snapshot instead of live.
     *
     * @param txSnapshot the snapshot name (e.g. {@code "_tx_xxx_v0"}), or {@code null}
     *                   to clear (post-commit/rollback)
     */
    void setActiveTxSnapshot(String txSnapshot) {
        if (txSnapshot == null) {
            activeTxSnapshot.remove();
        } else {
            activeTxSnapshot.set(txSnapshot);
        }
    }

    /** Returns the active tx snapshot for this thread, or {@code null} if none. */
    String getActiveTxSnapshot() {
        return activeTxSnapshot.get();
    }

    /**
     * Intercepts saves:
     * <ul>
     *   <li>If there is an active tx snapshot, redirects live-snapshot writes to the
     *       tx snapshot dir (for explicit-transaction mode).</li>
     *   <li>If no tx snapshot is active (auto-commit mode), creates a micro tx snapshot,
     *       saves the fragment there, immediately calls {@link #commitDelta} to push to
     *       master, then cleans up the micro tx dir.</li>
     * </ul>
     */
    @Override
    public void save(Fragment fragment) throws MdbException {
        String tx = activeTxSnapshot.get();
        FragmentId id = fragment.id();
        boolean isLiveSnapshot = id.snapshot() == null || id.snapshot().isBlank()
                || "_live".equals(id.snapshot());

        if (!isLiveSnapshot) {
            // Non-live snapshot (e.g. explicit tx snapshot) — write normally
            super.save(fragment);
            return;
        }

        if (tx != null) {
            // Explicit tx: redirect to tx snapshot
            FragmentId txId = new FragmentId(tx, id.namespace(), id.table(), id.column(),
                    id.fragmentId());
            super.save(Fragment.uncompressed(txId, fragment.data()));
            return;
        }

        // Auto-commit mode: wrap in a micro transaction and push to master immediately
        String microTx = "_tx_ac_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8) + "_v0";
        FragmentId txId = new FragmentId(microTx, id.namespace(), id.table(), id.column(),
                id.fragmentId());
        super.save(Fragment.uncompressed(txId, fragment.data()));
        try {
            commitDelta(microTx, "_live");
        } catch (RemoteCommitException e) {
            if (e.result() != null && e.result().conflictFragmentId() >= 0) {
                throw new MdbException(
                        "Distributed commit conflict on fragment "
                        + e.result().conflictFragmentId()
                        + " — retry the transaction", e);
            }
            throw new MdbException(
                    "Distributed commit failed [remote→master auto-commit]: " + e.getMessage(), e);
        }
    }

    /**
     * Intercepts loads: if there is an active tx snapshot, check the tx dir first,
     * then fall back to the parent (live) load.
     */
    @Override
    public Fragment load(FragmentId id) throws MdbException {
        String tx = activeTxSnapshot.get();
        if (tx != null && (id.snapshot() == null || id.snapshot().isBlank()
                || "_live".equals(id.snapshot()))) {
            // Try tx snapshot first (reads dirty data within the same tx)
            FragmentId txId = new FragmentId(tx, id.namespace(), id.table(), id.column(),
                    id.fragmentId());
            Fragment f = super.load(txId);
            if (f != null) return f;
        }
        return super.load(id);
    }

    /**
     * Pushes the tx delta to master instead of committing locally.
     *
     * @throws RemoteCommitException if the master rejects the delta (conflict or error)
     * @throws MdbException          on local I/O error
     */
    @Override
    public String commitDelta(String txSnapshot, String targetSnapshot) throws MdbException {
        Path txDir = basePath.resolve(txSnapshot);
        ssg.mdb.distributed.api.RemoteCommitResult result;
        try {
            result = masterChannel.pushDelta(txDir, targetSnapshot);
        } catch (IOException e) {
            throw new RemoteCommitException("master unreachable: " + e.getMessage(), e);
        }
        if (!result.success()) {
            throw new RemoteCommitException(result);
        }
        return result.mergedSnapshotName();
    }

    /**
     * Vacuum is master-only.
     *
     * @throws UnsupportedOperationException always
     */
    @Override
    public VacuumResult vacuum(VacuumRequest request) throws MdbException {
        throw new UnsupportedOperationException(
                "Vacuum may only be performed on the MASTER node. This is a REMOTE node.");
    }
}
