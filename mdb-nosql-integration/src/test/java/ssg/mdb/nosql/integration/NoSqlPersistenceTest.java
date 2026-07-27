package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.Test;
import ssg.mdb.nosql.bridge.MdbCollectionSerializer;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.nosql.bridge.SimpleJson;
import ssg.mdb.nosql.bridge.TrackingNoSqlCollection;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.dialects.NoSqlDialect;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests specifically targeting the MDB persistence layer for NoSQL.
 */
class NoSqlPersistenceTest extends NoSqlIntegrationTestBase {

    // ── SimpleJson round-trip tests ───────────────────────────────────────────

    @Test
    void testSimpleJsonStringRoundTrip() {
        String json = SimpleJson.toJson("hello \"world\"");
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isEqualTo("hello \"world\"");
    }

    @Test
    void testSimpleJsonLongRoundTrip() {
        String json = SimpleJson.toJson(42L);
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isEqualTo(42L);
    }

    @Test
    void testSimpleJsonDoubleRoundTrip() {
        String json = SimpleJson.toJson(3.14);
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isEqualTo(3.14);
    }

    @Test
    void testSimpleJsonBooleanRoundTrip() {
        assertThat(SimpleJson.fromJson(SimpleJson.toJson(true))).isEqualTo(true);
        assertThat(SimpleJson.fromJson(SimpleJson.toJson(false))).isEqualTo(false);
    }

    @Test
    void testSimpleJsonNullRoundTrip() {
        assertThat(SimpleJson.fromJson("null")).isNull();
    }

    @Test
    void testSimpleJsonListRoundTrip() {
        List<Object> list = new java.util.ArrayList<>();
        list.add(1L);
        list.add("two");
        list.add(true);
        list.add(null);
        String json = SimpleJson.toJson(list);
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isInstanceOf(List.class);
        List<?> parsedList = (List<?>) parsed;
        assertThat(parsedList).hasSize(4);
        assertThat(parsedList.get(0)).isEqualTo(1L);
        assertThat(parsedList.get(1)).isEqualTo("two");
        assertThat(parsedList.get(2)).isEqualTo(true);
        assertThat(parsedList.get(3)).isNull();
    }

    @Test
    void testSimpleJsonMapRoundTrip() {
        Map<String, Object> map = Map.of("name", "Alice", "age", 30L);
        String json = SimpleJson.toJson(map);
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> parsedMap = (Map<String, Object>) parsed;
        assertThat(parsedMap).containsEntry("name", "Alice").containsEntry("age", 30L);
    }

    @Test
    void testSimpleJsonNestedStructure() {
        String json = "{\"a\":{\"b\":[1,2,3]},\"c\":null}";
        Object parsed = SimpleJson.fromJson(json);
        assertThat(parsed).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) parsed;
        assertThat(map.get("c")).isNull();
        assertThat(map.get("a")).isInstanceOf(Map.class);
    }

    @Test
    void testSimpleJsonSpecialCharacters() {
        String original = "tab\there\nnewline\\backslash";
        String json = SimpleJson.toJson(original);
        assertThat(SimpleJson.fromJson(json)).isEqualTo(original);
    }

    // ── MdbCollectionSerializer round-trip tests ──────────────────────────────

    @Test
    void testSerializerEmptyCollection() {
        byte[] bytes = MdbCollectionSerializer.serialize(List.of());
        List<Document> docs = MdbCollectionSerializer.deserialize(bytes);
        assertThat(docs).isEmpty();
    }

    @Test
    void testSerializerSingleDocument() {
        Document doc = Document.of("_id", "1", "name", "Alice", "age", 30L);
        byte[] bytes = MdbCollectionSerializer.serialize(List.of(doc));
        List<Document> docs = MdbCollectionSerializer.deserialize(bytes);
        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).get("_id")).isEqualTo("1");
        assertThat(docs.get(0).get("name")).isEqualTo("Alice");
        assertThat(docs.get(0).get("age")).isEqualTo(30L);
    }

    @Test
    void testSerializerMultipleDocuments() {
        List<Document> input = List.of(
            Document.of("_id", "1", "x", 10L),
            Document.of("_id", "2", "x", 20L),
            Document.of("_id", "3", "x", 30L)
        );
        byte[] bytes = MdbCollectionSerializer.serialize(input);
        List<Document> output = MdbCollectionSerializer.deserialize(bytes);
        assertThat(output).hasSize(3);
        for (int i = 0; i < 3; i++) {
            assertThat(output.get(i).get("_id")).isEqualTo(String.valueOf(i + 1));
        }
    }

    // ── TrackingNoSqlCollection tracking tests ────────────────────────────────

    @Test
    void testTrackingCollectionAccumulatesModifiedIds() {
        NoSqlCollection col = db.getCollection("tracking_test");
        assertThat(col).isInstanceOf(TrackingNoSqlCollection.class);
        TrackingNoSqlCollection tracking = (TrackingNoSqlCollection) col;

        col.insertOne(Document.of("_id", "a", "val", 1L));
        col.insertOne(Document.of("_id", "b", "val", 2L));

        assertThat(tracking.modifiedIds()).hasSizeGreaterThanOrEqualTo(1);
    }

    @Test
    void testTrackingClearedAfterPersist() {
        NoSqlCollection col = db.getCollection("clear_test");
        col.insertOne(Document.of("_id", "x", "v", 99L));

        TrackingNoSqlCollection tracking = db.trackingCollection("clear_test");
        assertThat(tracking).isNotNull();

        db.persistCollection("clear_test");
        assertThat(tracking.modifiedIds()).isEmpty();
    }

    // ── commitAll + reload tests ──────────────────────────────────────────────

    @Test
    void testCommitAllFlushesToMdb() throws Exception {
        // Insert documents
        db.getCollection("persist_test").insertMany(List.of(
            Document.of("_id", "1", "value", "alpha"),
            Document.of("_id", "2", "value", "beta")
        ));

        db.commitAll();

        // Verify fragment exists in the store
        ssg.mdb.api.FragmentId fid = new ssg.mdb.api.FragmentId(
            "", "public", "nosql_persist_test", "_data", 0L);
        assertThat(fragmentStore.exists(fid)).isTrue();
    }

    @Test
    void testReloadLoadsFromMdb() throws Exception {
        // Write documents and persist
        db.getCollection("reload_test").insertMany(List.of(
            Document.of("_id", "100", "name", "Alice"),
            Document.of("_id", "200", "name", "Bob")
        ));
        db.commitAll();

        // Create a new database instance over the same fragment store
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(fragmentStore, "public", NoSqlDialect.MONGODB);
        db2.loadCollection("reload_test");

        List<Document> docs = db2.getCollection("reload_test").find().toList();
        assertThat(docs).hasSize(2);
        db2.close();
    }

    @Test
    void testPartialFragmentDecisionWhenLessThan25Percent() {
        // Insert 100 docs
        for (int i = 0; i < 100; i++) {
            db.getCollection("partial_test").insertOne(Document.of("_id", "id" + i, "v", (long) i));
        }
        db.commitAll();

        // Reload in fresh db
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(fragmentStore, "public", NoSqlDialect.MONGODB);
        db2.loadCollection("partial_test");

        // Modify only 10 documents (10% < 25% threshold)
        for (int i = 0; i < 10; i++) {
            db2.getCollection("partial_test").updateOne(
                Document.of("_id", "id" + i),
                Document.of("$set", Document.of("v", (long)(i + 1000)))
            );
        }

        TrackingNoSqlCollection tracking = db2.trackingCollection("partial_test");
        assertThat(tracking).isNotNull();
        boolean usePartial = tracking.analysePartialFragments();
        assertThat(usePartial).isTrue(); // 10/100 < 25%
        db2.close();
    }
}
