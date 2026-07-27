package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.server.FileFragmentStore;

import java.nio.file.Path;

/**
 * A {@link FileFragmentStore} that automatically materializes delta snapshots into
 * the live ({@code _live}) directory after each {@link #commitDelta} call.
 *
 * <p>This is used on the MASTER node in distributed SQL deployments. Normally,
 * {@link #commitDelta} creates a {@code _delta_xxx_of__live} snapshot that is
 * only visible when explicitly reading from that snapshot name. By materializing
 * the delta back into {@code _live}, all subsequent reads from the live snapshot
 * (the default for SQL queries) immediately see the committed data.
 *
 * <p>This class extends {@link FileFragmentStore} (not final) and adds the
 * post-commit materialize step.
 */
final class AutoMaterializingFragmentStore extends FileFragmentStore {

    AutoMaterializingFragmentStore(Path basePath) {
        super(basePath);
    }

    /**
     * Commits the delta and materializes the result into {@code _live}.
     *
     * @param txSnapshot     the tx snapshot containing changed fragments
     * @param targetSnapshot the base snapshot for the delta
     * @return the name of the merged delta snapshot (as usual)
     */
    @Override
    public String commitDelta(String txSnapshot, String targetSnapshot) throws MdbException {
        String mergedSnapshot = super.commitDelta(txSnapshot, targetSnapshot);
        // Materialize the delta chain into _live so SQL reads can see it immediately
        materializeSnapshot(mergedSnapshot, "");
        return mergedSnapshot;
    }
}
