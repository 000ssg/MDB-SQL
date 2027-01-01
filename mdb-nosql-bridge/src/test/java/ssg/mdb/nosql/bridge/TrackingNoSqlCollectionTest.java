package ssg.mdb.nosql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.FindResult;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.WriteResult;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link TrackingNoSqlCollection} — the modified-`_id`
 * tracking that partial-fragment analysis depends on.
 */
class TrackingNoSqlCollectionTest {

    private FakeNoSqlCollection fake;
    private TrackingNoSqlCollection tracking;

    @BeforeEach
    void setUp() {
        fake = new FakeNoSqlCollection("users");
        tracking = new TrackingNoSqlCollection(fake);
    }

    // ------------------------------------------------------------------
    // Tracking on writes
    // ------------------------------------------------------------------

    @Test
    void insertOne_tracksAssignedAndExplicitIds() {
        // _id assigned by the collection when absent
        tracking.insertOne(Document.of("name", "a"));
        // explicit _id
        tracking.insertOne(Document.of("_id", "explicit", "name", "b"));

        assertThat(tracking.modifiedIds()).contains("explicit");
        assertThat(tracking.modifiedIds()).hasSize(2);
    }

    @Test
    void insertMany_tracksAllIds() {
        tracking.insertMany(List.of(
                Document.of("_id", "x1", "v", 1L),
                Document.of("_id", "x2", "v", 2L)));

        assertThat(tracking.modifiedIds()).containsExactlyInAnyOrder("x1", "x2");
    }

    @Test
    void updateTracksMatchingIdsOnly() {
        fake.docs().add(Document.of("_id", "u1", "age", 20L));
        fake.docs().add(Document.of("_id", "u2", "age", 30L));

        tracking.updateMany(Document.of("age", 20L), Document.of("age", 21L));

        assertThat(tracking.modifiedIds()).containsExactly("u1");
    }

    @Test
    void updateWithNoMatches_tracksNothing() {
        fake.docs().add(Document.of("_id", "u1", "age", 20L));

        tracking.updateOne(Document.of("age", 99L), Document.of("age", 1L));

        assertThat(tracking.modifiedIds()).isEmpty();
    }

    @Test
    void updatePreScanFailure_isNonCritical() {
        // A failing pre-scan must not break the update itself
        fake.findFails = true;
        fake.docs().add(Document.of("_id", "u1", "v", 1L));

        WriteResult result = tracking.updateOne(Document.of("v", 1L), Document.of("v", 2L));

        assertThat(result.wasAcknowledged()).isTrue();
        assertThat(tracking.modifiedIds()).isEmpty(); // nothing tracked, no exception
    }

    @Test
    void replaceAndDeleteTrackMatchingIds() {
        fake.docs().add(Document.of("_id", "d1", "v", 1L));
        fake.docs().add(Document.of("_id", "d2", "v", 2L));

        tracking.replaceOne(Document.of("v", 1L), Document.of("_id", "d1", "v", 9L));
        tracking.deleteOne(Document.of("v", 9L));
        tracking.deleteMany(Document.of("v", 2L));

        assertThat(tracking.modifiedIds()).containsExactlyInAnyOrder("d1", "d2");
    }

    // ------------------------------------------------------------------
    // Tracking lifecycle
    // ------------------------------------------------------------------

    @Test
    void clearModifiedTracking_emptiesTheSet() {
        tracking.insertOne(Document.of("_id", "k", "v", 1L));
        tracking.clearModifiedTracking();
        assertThat(tracking.modifiedIds()).isEmpty();
    }

    @Test
    void drop_clearsTrackingAndDelegates() {
        tracking.insertOne(Document.of("_id", "k", "v", 1L));
        tracking.drop();

        assertThat(fake.dropped).isTrue();
        assertThat(tracking.modifiedIds()).isEmpty();
    }

    @Test
    void modifiedIds_isUnmodifiableView() {
        tracking.insertOne(Document.of("_id", "k", "v", 1L));
        assertThatThrownBy(() -> tracking.modifiedIds().add("hack"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void delegate_accessors() {
        assertThat(tracking.delegate()).isSameAs(fake);
        assertThat(tracking.name()).isEqualTo("users");
    }

    // ------------------------------------------------------------------
    // Passthrough
    // ------------------------------------------------------------------

    @Test
    void readsAndCountPassThrough() {
        fake.docs().add(Document.of("_id", "p1", "v", 1L));

        assertThat(tracking.find().toList()).hasSize(1);
        assertThat(tracking.find(Document.of("v", 1L)).toList()).hasSize(1);
        assertThat(tracking.findOne(Document.of("_id", "p1"))).isPresent();
        assertThat(tracking.count()).isEqualTo(1);
        assertThat(tracking.count(Document.of("v", 1L))).isEqualTo(1);
        assertThat(tracking.estimatedDocumentCount()).isEqualTo(1);
        // reads do not modify the tracking set
        assertThat(tracking.modifiedIds()).isEmpty();
    }

    // ------------------------------------------------------------------
    // Partial-fragment analysis
    // ------------------------------------------------------------------

    @Test
    void analysePartialFragments_prefersPartialForFewChanges() {
        for (int i = 0; i < 40; i++) {
            fake.docs().add(Document.of("_id", "r" + i, "v", (long) i));
        }
        // 9 of 49 modified (~18%) < the 25% threshold → partial preferred
        for (int i = 0; i < 9; i++) {
            tracking.insertOne(Document.of("_id", "m" + i, "v", (long) i));
        }

        assertThat(tracking.analysePartialFragments()).isTrue();
    }

    @Test
    void analysePartialFragments_prefersFullForManyChanges() {
        for (int i = 0; i < 10; i++) {
            fake.docs().add(Document.of("_id", "r" + i, "v", (long) i));
        }
        // 10 of 10 modified → 100% ≥ 25%
        for (int i = 0; i < 10; i++) {
            tracking.insertOne(Document.of("_id", "m" + i, "v", (long) i));
        }

        assertThat(tracking.analysePartialFragments()).isFalse();
    }

    @Test
    void analysePartialFragments_emptyCollection_prefersFull() {
        // total = 0 → preferPartial is false regardless of modified count
        assertThat(tracking.analysePartialFragments()).isFalse();
    }

    // ------------------------------------------------------------------
    // In-memory fake delegate
    // ------------------------------------------------------------------

    /** Minimal in-memory {@link NoSqlCollection} for tracking tests. */
    private static final class FakeNoSqlCollection implements NoSqlCollection {
        private final String name;
        private final List<Document> docs = new ArrayList<>();
        private final AtomicLong idSeq = new AtomicLong();
        boolean findFails = false;
        boolean dropped = false;

        FakeNoSqlCollection(String name) { this.name = name; }
        List<Document> docs() { return docs; }

        private List<Document> matching(Document filter) {
            if (filter == null) return List.copyOf(docs);
            return docs.stream().filter(d -> matches(d, filter)).collect(Collectors.toList());
        }

        private static boolean matches(Document doc, Document filter) {
            for (var e : filter.entrySet()) {
                if (!java.util.Objects.equals(doc.get(e.getKey()), e.getValue())) return false;
            }
            return true;
        }

        private FindResult result(List<Document> list) {
            return new FindResult() {
                @Override public List<Document> toList() { return list; }
                @Override public long count() { return list.size(); }
                @Override public FindResult sort(String f, int d) { return this; }
                @Override public FindResult limit(int n) { return this; }
                @Override public FindResult skip(int n) { return this; }
                @Override public FindResult project(String... f) { return this; }
                @Override public FindResult projectExclude(String... f) { return this; }
                @Override public Iterator<Document> iterator() { return list.iterator(); }
            };
        }

        @Override public String name() { return name; }

        @Override
        public WriteResult insertOne(Document doc) {
            if (doc.get(Document.ID_FIELD) == null) doc.put(Document.ID_FIELD, "gen" + idSeq.incrementAndGet());
            docs.add(doc);
            return WriteResult.inserted(1, List.of(doc.id()));
        }

        @Override
        public WriteResult insertMany(List<Document> list) {
            for (Document d : list) insertOne(d);
            return WriteResult.inserted(list.size(), list.stream().map(Document::id).toList());
        }

        @Override public FindResult find() { return result(matching(null)); }

        @Override
        public FindResult find(Document filter) {
            if (findFails) throw new IllegalStateException("simulated scan failure");
            return result(matching(filter));
        }

        @Override public Optional<Document> findOne(Document filter) {
            return matching(filter).stream().findFirst();
        }

        @Override public long count() { return docs.size(); }
        @Override public long count(Document filter) { return matching(filter).size(); }
        @Override public long estimatedDocumentCount() { return docs.size(); }

        @Override
        public WriteResult updateOne(Document filter, Document update) {
            int n = 0;
            for (Document d : matching(filter)) { d.putAll(update); n++; if (n == 1) break; }
            return n > 0 ? WriteResult.modified(n) : WriteResult.none();
        }

        @Override
        public WriteResult updateMany(Document filter, Document update) {
            int n = 0;
            for (Document d : matching(filter)) { d.putAll(update); n++; }
            return n > 0 ? WriteResult.modified(n) : WriteResult.none();
        }

        @Override
        public WriteResult replaceOne(Document filter, Document replacement) {
            List<Document> m = matching(filter);
            if (m.isEmpty()) return WriteResult.none();
            docs.remove(m.get(0));
            docs.add(replacement);
            return WriteResult.modified(1);
        }

        @Override
        public WriteResult deleteOne(Document filter) {
            List<Document> m = matching(filter);
            if (m.isEmpty()) return WriteResult.none();
            docs.remove(m.get(0));
            return WriteResult.deleted(1);
        }

        @Override
        public WriteResult deleteMany(Document filter) {
            int n = 0;
            for (Document d : matching(filter)) { if (docs.remove(d)) n++; }
            return n > 0 ? WriteResult.deleted(n) : WriteResult.none();
        }

        @Override public List<Object> distinct(String field) {
            return docs.stream().map(d -> d.get(field)).distinct().collect(Collectors.toList());
        }

        @Override public List<Object> distinct(String field, Document filter) {
            return matching(filter).stream().map(d -> d.get(field)).distinct().collect(Collectors.toList());
        }

        @Override public List<Document> aggregate(List<Document> pipeline) { return List.copyOf(docs); }

        @Override public void createIndex(Document keys, boolean unique) { /* no-op */ }

        @Override public void drop() { docs.clear(); dropped = true; }
    }
}
