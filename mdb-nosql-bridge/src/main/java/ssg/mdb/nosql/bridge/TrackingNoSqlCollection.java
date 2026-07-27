package ssg.mdb.nosql.bridge;

import ssg.mdb.api.PartialFragmentDecider;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.FindResult;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.WriteResult;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A {@link NoSqlCollection} decorator that tracks which document {@code _id}s have been
 * modified (inserted, updated, replaced, or deleted), enabling partial-fragment decisions
 * via {@link PartialFragmentDecider}.
 *
 * <p>All operations are delegated to the wrapped collection.
 */
public final class TrackingNoSqlCollection implements NoSqlCollection {

    private static final System.Logger log = System.getLogger(TrackingNoSqlCollection.class.getName());

    private final NoSqlCollection delegate;
    private final Set<Object> modifiedIds = new HashSet<>();

    public TrackingNoSqlCollection(NoSqlCollection delegate) {
        this.delegate = delegate;
    }

    // ── Insert ─────────────────────────────────────────────────────────────────

    @Override
    public WriteResult insertOne(Document doc) {
        WriteResult result = delegate.insertOne(doc);
        if (result.wasAcknowledged()) {
            // The collection assigns _id if absent; retrieve it from the doc
            trackInserted(result.insertedIds());
            Object id = doc.get(Document.ID_FIELD);
            if (id != null) modifiedIds.add(id);
        }
        return result;
    }

    @Override
    public WriteResult insertMany(List<Document> docs) {
        WriteResult result = delegate.insertMany(docs);
        if (result.wasAcknowledged()) {
            trackInserted(result.insertedIds());
            for (Document doc : docs) {
                Object id = doc.get(Document.ID_FIELD);
                if (id != null) modifiedIds.add(id);
            }
        }
        return result;
    }

    private void trackInserted(List<Object> ids) {
        if (ids != null) modifiedIds.addAll(ids);
    }

    // ── Find ───────────────────────────────────────────────────────────────────

    @Override
    public FindResult find() {
        return delegate.find();
    }

    @Override
    public FindResult find(Document filter) {
        return delegate.find(filter);
    }

    @Override
    public Optional<Document> findOne(Document filter) {
        return delegate.findOne(filter);
    }

    // ── Count ──────────────────────────────────────────────────────────────────

    @Override
    public long count() {
        return delegate.count();
    }

    @Override
    public long count(Document filter) {
        return delegate.count(filter);
    }

    @Override
    public long estimatedDocumentCount() {
        return delegate.estimatedDocumentCount();
    }

    // ── Update ─────────────────────────────────────────────────────────────────

    @Override
    public WriteResult updateOne(Document filter, Document update) {
        // Track by finding affected docs before update
        trackMatchingIds(filter);
        return delegate.updateOne(filter, update);
    }

    @Override
    public WriteResult updateMany(Document filter, Document update) {
        trackMatchingIds(filter);
        return delegate.updateMany(filter, update);
    }

    @Override
    public WriteResult replaceOne(Document filter, Document replacement) {
        trackMatchingIds(filter);
        return delegate.replaceOne(filter, replacement);
    }

    // ── Delete ─────────────────────────────────────────────────────────────────

    @Override
    public WriteResult deleteOne(Document filter) {
        trackMatchingIds(filter);
        return delegate.deleteOne(filter);
    }

    @Override
    public WriteResult deleteMany(Document filter) {
        trackMatchingIds(filter);
        return delegate.deleteMany(filter);
    }

    private void trackMatchingIds(Document filter) {
        try {
            FindResult matches = delegate.find(filter);
            for (Document doc : matches.toList()) {
                Object id = doc.get(Document.ID_FIELD);
                if (id != null) modifiedIds.add(id);
            }
        } catch (Exception e) {
            // Non-critical — cannot determine affected IDs; log and continue
            log.log(System.Logger.Level.DEBUG, "Could not pre-scan for modified IDs in collection {0}: {1}", delegate.name(), e.getMessage());
        }
    }

    // ── Distinct ──────────────────────────────────────────────────────────────

    @Override
    public List<Object> distinct(String field) {
        return delegate.distinct(field);
    }

    @Override
    public List<Object> distinct(String field, Document filter) {
        return delegate.distinct(field, filter);
    }

    // ── Aggregate ─────────────────────────────────────────────────────────────

    @Override
    public List<Document> aggregate(List<Document> pipeline) {
        return delegate.aggregate(pipeline);
    }

    // ── Index ─────────────────────────────────────────────────────────────────

    @Override
    public void createIndex(Document keys, boolean unique) {
        delegate.createIndex(keys, unique);
    }

    // ── Drop ──────────────────────────────────────────────────────────────────

    @Override
    public void drop() {
        modifiedIds.clear();
        delegate.drop();
    }

    // ── Name ──────────────────────────────────────────────────────────────────

    @Override
    public String name() {
        return delegate.name();
    }

    // ── Tracking accessors ────────────────────────────────────────────────────

    /**
     * Returns an unmodifiable view of the modified document IDs accumulated since
     * the last call to {@link #clearModifiedTracking()}.
     */
    public Set<Object> modifiedIds() {
        return Collections.unmodifiableSet(modifiedIds);
    }

    /** Clears the set of modified IDs. Should be called after a successful persist. */
    public void clearModifiedTracking() {
        modifiedIds.clear();
    }

    /**
     * Analyses whether a partial fragment save is preferable to a full save.
     *
     * <p>Uses {@link PartialFragmentDecider#preferPartial} with the count of modified
     * documents vs. the total document count.
     *
     * @return {@code true} if partial save is preferred (fewer than 25% of documents modified)
     */
    public boolean analysePartialFragments() {
        int modified = modifiedIds.size();
        long total = delegate.count();
        boolean usePartial = PartialFragmentDecider.preferPartial(modified, (int) Math.min(total, Integer.MAX_VALUE));
        log.log(System.Logger.Level.DEBUG, "collection={0} modified={1}/{2} preferPartial={3}", name(), modified, total, usePartial);
        return usePartial;
    }

    /** Returns the underlying (unwrapped) collection. */
    public NoSqlCollection delegate() {
        return delegate;
    }
}
