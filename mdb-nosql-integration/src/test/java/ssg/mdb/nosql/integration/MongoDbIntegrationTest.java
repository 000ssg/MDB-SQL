package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.Test;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.WriteResult;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.mongodb.MongoCollection;
import ssg.pex.nosql.dialects.mongodb.MongoDbDatabase;
import ssg.pex.nosql.dialects.mongodb.MongoQuery;
import ssg.pex.nosql.dialects.mongodb.MongoUpdate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for MongoDB dialect backed by MDB fragment store.
 */
class MongoDbIntegrationTest extends NoSqlIntegrationTestBase {

    private MongoDbDatabase mongo() {
        return db.asMongoDb();
    }

    // ── Basic CRUD ────────────────────────────────────────────────────────────

    @Test
    void testInsertOneAndFind() {
        MongoCollection col = mongo().getMongoCollection("users");
        col.insertOne(Document.of("_id", "1", "name", "Alice", "age", 30L));

        List<Document> result = col.find().toList();
        assertThat(result).hasSize(1);
        assertThat(result.get(0).get("name")).isEqualTo("Alice");
    }

    @Test
    void testInsertManyAndCount() {
        MongoCollection col = mongo().getMongoCollection("products");
        col.insertMany(List.of(
            Document.of("_id", "p1", "name", "Widget", "price", 9.99),
            Document.of("_id", "p2", "name", "Gadget", "price", 19.99),
            Document.of("_id", "p3", "name", "Doohickey", "price", 4.99)
        ));
        assertThat(col.count()).isEqualTo(3);
    }

    @Test
    void testUpdateOne() {
        MongoCollection col = mongo().getMongoCollection("inventory");
        col.insertOne(Document.of("_id", "item1", "qty", 10L));

        WriteResult result = col.updateOne(
            MongoQuery.eq("_id", "item1"),
            MongoUpdate.set("qty", 20L)
        );
        assertThat(result.modifiedCount()).isGreaterThanOrEqualTo(1);

        Optional<Document> updated = col.findOne(MongoQuery.eq("_id", "item1"));
        assertThat(updated).isPresent();
        assertThat(updated.get().get("qty")).isEqualTo(20L);
    }

    @Test
    void testUpdateMany() {
        MongoCollection col = mongo().getMongoCollection("scores");
        col.insertMany(List.of(
            Document.of("_id", "s1", "score", 60L, "passed", false),
            Document.of("_id", "s2", "score", 45L, "passed", false),
            Document.of("_id", "s3", "score", 80L, "passed", false)
        ));

        col.updateMany(
            MongoQuery.gte("score", 50L),
            MongoUpdate.set("passed", true)
        );

        long passed = col.countDocuments(MongoQuery.eq("passed", true));
        assertThat(passed).isEqualTo(2);
    }

    @Test
    void testDeleteOne() {
        MongoCollection col = mongo().getMongoCollection("items");
        col.insertMany(List.of(
            Document.of("_id", "i1", "active", true),
            Document.of("_id", "i2", "active", false)
        ));

        col.deleteOne(MongoQuery.eq("active", false));
        assertThat(col.count()).isEqualTo(1);
    }

    @Test
    void testDeleteMany() {
        MongoCollection col = mongo().getMongoCollection("logs");
        for (int i = 0; i < 5; i++) {
            col.insertOne(Document.of("_id", "log" + i, "level", i < 3 ? "DEBUG" : "ERROR"));
        }
        col.deleteMany(MongoQuery.eq("level", "DEBUG"));
        assertThat(col.count()).isEqualTo(2);
    }

    @Test
    void testReplaceOne() {
        MongoCollection col = mongo().getMongoCollection("replace_test");
        col.insertOne(Document.of("_id", "r1", "x", 1L, "y", 2L));

        col.replaceOne(Document.of("_id", "r1"), Document.of("_id", "r1", "x", 100L));

        Optional<Document> found = col.findOne(MongoQuery.eq("_id", "r1"));
        assertThat(found).isPresent();
        assertThat(found.get().get("x")).isEqualTo(100L);
        assertThat(found.get().containsKey("y")).isFalse();
    }

    // ── MongoQuery operators ──────────────────────────────────────────────────

    @Test
    void testQueryGtLt() {
        MongoCollection col = mongo().getMongoCollection("nums");
        for (int i = 1; i <= 10; i++) {
            col.insertOne(Document.of("_id", "n" + i, "v", (long) i));
        }

        long gtFive = col.countDocuments(MongoQuery.gt("v", 5L));
        assertThat(gtFive).isEqualTo(5);

        long ltThree = col.countDocuments(MongoQuery.lt("v", 3L));
        assertThat(ltThree).isEqualTo(2);
    }

    @Test
    void testQueryIn() {
        MongoCollection col = mongo().getMongoCollection("statuses");
        col.insertMany(List.of(
            Document.of("_id", "a", "status", "active"),
            Document.of("_id", "b", "status", "inactive"),
            Document.of("_id", "c", "status", "pending")
        ));

        long count = col.countDocuments(MongoQuery.in("status", List.of("active", "pending")));
        assertThat(count).isEqualTo(2);
    }

    @Test
    void testQueryNe() {
        MongoCollection col = mongo().getMongoCollection("ne_test");
        col.insertMany(List.of(
            Document.of("_id", "1", "type", "A"),
            Document.of("_id", "2", "type", "B"),
            Document.of("_id", "3", "type", "A")
        ));

        long notA = col.countDocuments(MongoQuery.ne("type", "A"));
        assertThat(notA).isEqualTo(1);
    }

    @Test
    void testQueryGteAndLte() {
        MongoCollection col = mongo().getMongoCollection("range_test");
        for (int i = 1; i <= 10; i++) {
            col.insertOne(Document.of("_id", "r" + i, "val", (long) i));
        }

        long inRange = col.countDocuments(MongoQuery.and(
            MongoQuery.gte("val", 3L),
            MongoQuery.lte("val", 7L)
        ));
        assertThat(inRange).isEqualTo(5);
    }

    @Test
    void testQueryAndOr() {
        MongoCollection col = mongo().getMongoCollection("logic_test");
        col.insertMany(List.of(
            Document.of("_id", "1", "a", 1L, "b", 10L),
            Document.of("_id", "2", "a", 2L, "b", 20L),
            Document.of("_id", "3", "a", 1L, "b", 30L)
        ));

        long orResult = col.countDocuments(MongoQuery.or(
            MongoQuery.eq("a", 2L),
            MongoQuery.gt("b", 25L)
        ));
        assertThat(orResult).isEqualTo(2);
    }

    // ── MongoUpdate operators ─────────────────────────────────────────────────

    @Test
    void testUpdateInc() {
        MongoCollection col = mongo().getMongoCollection("counters");
        col.insertOne(Document.of("_id", "c1", "count", 5L));

        col.updateOne(
            MongoQuery.eq("_id", "c1"),
            MongoUpdate.inc("count", 3L)
        );

        Optional<Document> doc = col.findOne(MongoQuery.eq("_id", "c1"));
        assertThat(doc).isPresent();
        // count should be 8
        assertThat(((Number) doc.get().get("count")).longValue()).isEqualTo(8L);
    }

    @Test
    void testUpdateUnset() {
        MongoCollection col = mongo().getMongoCollection("unset_test");
        col.insertOne(Document.of("_id", "u1", "keep", "yes", "remove", "bye"));

        col.updateOne(
            MongoQuery.eq("_id", "u1"),
            MongoUpdate.unset("remove")
        );

        Optional<Document> doc = col.findOne(MongoQuery.eq("_id", "u1"));
        assertThat(doc).isPresent();
        assertThat(doc.get().containsKey("remove")).isFalse();
        assertThat(doc.get().get("keep")).isEqualTo("yes");
    }

    @Test
    void testUpdatePush() {
        MongoCollection col = mongo().getMongoCollection("push_test");
        col.insertOne(Document.of("_id", "list1", "tags", List.of("a", "b")));

        col.updateOne(
            MongoQuery.eq("_id", "list1"),
            MongoUpdate.push("tags", "c")
        );

        Optional<Document> doc = col.findOne(MongoQuery.eq("_id", "list1"));
        assertThat(doc).isPresent();
        @SuppressWarnings("unchecked")
        List<Object> tags = (List<Object>) doc.get().get("tags");
        assertThat(tags).containsExactly("a", "b", "c");
    }

    // ── Aggregation ───────────────────────────────────────────────────────────

    @Test
    void testAggregateMatch() {
        MongoCollection col = mongo().getMongoCollection("agg_match");
        col.insertMany(List.of(
            Document.of("_id", "1", "dept", "eng", "salary", 80000L),
            Document.of("_id", "2", "dept", "mkt", "salary", 60000L),
            Document.of("_id", "3", "dept", "eng", "salary", 90000L)
        ));

        List<Document> result = col.aggregate(List.of(
            Document.of("$match", Document.of("dept", "eng"))
        ));
        assertThat(result).hasSize(2);
    }

    @Test
    void testAggregateGroupCount() {
        MongoCollection col = mongo().getMongoCollection("agg_group");
        col.insertMany(List.of(
            Document.of("_id", "1", "category", "A"),
            Document.of("_id", "2", "category", "B"),
            Document.of("_id", "3", "category", "A"),
            Document.of("_id", "4", "category", "A")
        ));

        List<Document> result = col.aggregate(List.of(
            Document.of("$group", Document.of("_id", "$category",
                "count", Document.of("$sum", 1L)))
        ));
        assertThat(result).hasSize(2);
    }

    @Test
    void testAggregateSort() {
        MongoCollection col = mongo().getMongoCollection("agg_sort");
        col.insertMany(List.of(
            Document.of("_id", "1", "val", 30L),
            Document.of("_id", "2", "val", 10L),
            Document.of("_id", "3", "val", 20L)
        ));

        List<Document> result = col.aggregate(List.of(
            Document.of("$sort", Document.of("val", 1L))
        ));
        assertThat(result).hasSize(3);
        assertThat(((Number) result.get(0).get("val")).longValue()).isEqualTo(10L);
    }

    @Test
    void testAggregateLimitAndSkip() {
        MongoCollection col = mongo().getMongoCollection("agg_limit");
        for (int i = 1; i <= 10; i++) {
            col.insertOne(Document.of("_id", "d" + i, "n", (long) i));
        }

        List<Document> result = col.aggregate(List.of(
            Document.of("$skip", 3L),
            Document.of("$limit", 4L)
        ));
        assertThat(result).hasSize(4);
    }

    // ── Multiple collections ──────────────────────────────────────────────────

    @Test
    void testMultipleCollectionsIndependent() {
        MongoDbDatabase mongo = mongo();
        MongoCollection col1 = mongo.getMongoCollection("colA");
        MongoCollection col2 = mongo.getMongoCollection("colB");

        col1.insertOne(Document.of("_id", "1", "src", "A"));
        col2.insertOne(Document.of("_id", "1", "src", "B"));
        col2.insertOne(Document.of("_id", "2", "src", "B"));

        assertThat(col1.count()).isEqualTo(1);
        assertThat(col2.count()).isEqualTo(2);
    }

    // ── Persist across commitAll + reload ─────────────────────────────────────

    @Test
    void testDocumentsPersistAcrossCommitAndReload() throws Exception {
        // Write documents via mongo interface
        MongoDbDatabase mongo = db.asMongoDb();
        MongoCollection col = mongo.getMongoCollection("users");
        col.insertMany(List.of(
            Document.of("_id", "u1", "name", "Alice"),
            Document.of("_id", "u2", "name", "Bob")
        ));

        // Persist to MDB
        db.commitAll();

        // Create fresh db, load from MDB
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(fragmentStore, "public", NoSqlDialect.MONGODB);
        db2.loadCollection("users");

        List<Document> docs = db2.asMongoDb().getMongoCollection("users").find().toList();
        assertThat(docs).hasSize(2);
        db2.close();
    }

    @Test
    void testModifiedTrackingIdentifiesChangedDocs() {
        // Insert then update — tracking should capture the updated doc's id
        db.getCollection("tracking_mongo");
        Document d = Document.of("_id", "m1", "v", 1L);
        db.getCollection("tracking_mongo").insertOne(d);
        db.commitAll(); // flush initial state

        // Re-update
        db.getCollection("tracking_mongo").updateOne(
            Document.of("_id", "m1"),
            Document.of("$set", Document.of("v", 2L))
        );

        ssg.mdb.nosql.bridge.TrackingNoSqlCollection tracking =
            db.trackingCollection("tracking_mongo");
        assertThat(tracking).isNotNull();
        assertThat(tracking.modifiedIds()).isNotEmpty();
    }

    // ── Distinct ─────────────────────────────────────────────────────────────

    @Test
    void testDistinct() {
        MongoCollection col = mongo().getMongoCollection("distinct_test");
        col.insertMany(List.of(
            Document.of("_id", "1", "color", "red"),
            Document.of("_id", "2", "color", "blue"),
            Document.of("_id", "3", "color", "red"),
            Document.of("_id", "4", "color", "green")
        ));

        List<Object> colors = col.distinct("color");
        assertThat(colors).hasSize(3).contains("red", "blue", "green");
    }

    @Test
    void testCreateIndex() {
        MongoCollection col = mongo().getMongoCollection("index_test");
        // Should not throw
        col.createIndex(Document.of("name", 1), false);
        col.insertOne(Document.of("_id", "1", "name", "Alice"));
        assertThat(col.count()).isEqualTo(1);
    }

    // ── findOne and empty results ─────────────────────────────────────────────

    @Test
    void testFindOneReturnsEmpty() {
        MongoCollection col = mongo().getMongoCollection("empty_test");
        Optional<Document> result = col.findOne(MongoQuery.eq("_id", "nonexistent"));
        assertThat(result).isEmpty();
    }

    @Test
    void testCountWithFilter() {
        MongoCollection col = mongo().getMongoCollection("count_filter");
        col.insertMany(List.of(
            Document.of("_id", "1", "active", true),
            Document.of("_id", "2", "active", false),
            Document.of("_id", "3", "active", true)
        ));
        assertThat(col.countDocuments(MongoQuery.eq("active", true))).isEqualTo(2);
    }
}
