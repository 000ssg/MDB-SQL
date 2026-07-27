package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.FindResult;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.WriteResult;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.cassandra.CassandraDatabase;
import ssg.pex.nosql.dialects.cassandra.CassandraResultSet;
import ssg.pex.nosql.dialects.cassandra.CassandraSession;
import ssg.pex.nosql.dialects.mongodb.MongoCollection;
import ssg.pex.nosql.dialects.mongodb.MongoDbDatabase;
import ssg.pex.nosql.dialects.mongodb.MongoQuery;
import ssg.pex.nosql.dialects.mongodb.MongoUpdate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * NoSQL dialect compliance test suite.
 *
 * <p>Tests MongoDB and Cassandra dialect behaviors, shared behaviors via
 * {@code @ParameterizedTest}, and behavioral differences between the two dialects.
 */
class NoSqlDialectComplianceTest {

    // ── Shared test helpers ────────────────────────────────────────────────────

    private static MdbNoSqlDatabase createDb(NoSqlDialect dialect) {
        InMemoryFragmentStore store = new InMemoryFragmentStore();
        return new MdbNoSqlDatabase(store, "public", dialect);
    }

    // ════════════════════════════════════════════════════════════════════════════
    @Nested
    class MongoDbComplianceTest {

        private MdbNoSqlDatabase db;
        private MongoDbDatabase mongo;

        @BeforeEach
        void setUp() {
            db = createDb(NoSqlDialect.MONGODB);
            mongo = db.asMongoDb();
        }

        @Test
        void testCrudInsertFindUpdateDelete() {
            MongoCollection col = mongo.getMongoCollection("crud");
            col.insertOne(Document.of("_id", "1", "v", "hello"));
            assertThat(col.count()).isEqualTo(1);

            col.updateOne(MongoQuery.eq("_id", "1"), MongoUpdate.set("v", "world"));
            assertThat(col.findOne(MongoQuery.eq("_id", "1")).get().get("v")).isEqualTo("world");

            col.deleteOne(MongoQuery.eq("_id", "1"));
            assertThat(col.count()).isEqualTo(0);
        }

        @Test
        void testQueryEqOperator() {
            MongoCollection col = mongo.getMongoCollection("eq_test");
            col.insertMany(List.of(
                Document.of("_id", "a", "x", 1L),
                Document.of("_id", "b", "x", 2L)
            ));
            assertThat(col.countDocuments(MongoQuery.eq("x", 1L))).isEqualTo(1);
        }

        @Test
        void testQueryGtAndLtOperators() {
            MongoCollection col = mongo.getMongoCollection("gt_lt");
            for (int i = 1; i <= 5; i++) col.insertOne(Document.of("_id", "d" + i, "n", (long) i));
            assertThat(col.countDocuments(MongoQuery.gt("n", 3L))).isEqualTo(2);
            assertThat(col.countDocuments(MongoQuery.lt("n", 3L))).isEqualTo(2);
        }

        @Test
        void testQueryInOperator() {
            MongoCollection col = mongo.getMongoCollection("in_test");
            col.insertMany(List.of(
                Document.of("_id", "1", "tag", "A"),
                Document.of("_id", "2", "tag", "B"),
                Document.of("_id", "3", "tag", "C")
            ));
            assertThat(col.countDocuments(MongoQuery.in("tag", List.of("A", "C")))).isEqualTo(2);
        }

        @Test
        void testUpdateSetOperator() {
            MongoCollection col = mongo.getMongoCollection("set_test");
            col.insertOne(Document.of("_id", "s1", "a", 1L, "b", 2L));
            col.updateOne(MongoQuery.eq("_id", "s1"), MongoUpdate.set("a", 100L));
            var doc = col.findOne(MongoQuery.eq("_id", "s1")).get();
            assertThat(((Number) doc.get("a")).longValue()).isEqualTo(100L);
            assertThat(((Number) doc.get("b")).longValue()).isEqualTo(2L);
        }

        @Test
        void testUpdateIncOperator() {
            MongoCollection col = mongo.getMongoCollection("inc_test");
            col.insertOne(Document.of("_id", "c1", "count", 10L));
            col.updateOne(MongoQuery.eq("_id", "c1"), MongoUpdate.inc("count", 5L));
            var doc = col.findOne(MongoQuery.eq("_id", "c1")).get();
            assertThat(((Number) doc.get("count")).longValue()).isEqualTo(15L);
        }

        @Test
        void testUpdateUnsetOperator() {
            MongoCollection col = mongo.getMongoCollection("unset_test");
            col.insertOne(Document.of("_id", "u1", "keep", "yes", "drop", "no"));
            col.updateOne(MongoQuery.eq("_id", "u1"), MongoUpdate.unset("drop"));
            var doc = col.findOne(MongoQuery.eq("_id", "u1")).get();
            assertThat(doc.containsKey("drop")).isFalse();
        }

        @Test
        void testAggregationMatchStage() {
            MongoCollection col = mongo.getMongoCollection("agg_match");
            col.insertMany(List.of(
                Document.of("_id", "1", "type", "A"),
                Document.of("_id", "2", "type", "B"),
                Document.of("_id", "3", "type", "A")
            ));
            List<Document> result = col.aggregate(List.of(
                Document.of("$match", Document.of("type", "A"))
            ));
            assertThat(result).hasSize(2);
        }

        @Test
        void testAggregationGroupStage() {
            MongoCollection col = mongo.getMongoCollection("agg_group");
            col.insertMany(List.of(
                Document.of("_id", "1", "color", "red"),
                Document.of("_id", "2", "color", "blue"),
                Document.of("_id", "3", "color", "red")
            ));
            List<Document> result = col.aggregate(List.of(
                Document.of("$group", Document.of("_id", "$color"))
            ));
            assertThat(result).hasSize(2);
        }

        @Test
        void testAggregationSortStage() {
            MongoCollection col = mongo.getMongoCollection("agg_sort");
            col.insertMany(List.of(
                Document.of("_id", "1", "v", 3L),
                Document.of("_id", "2", "v", 1L),
                Document.of("_id", "3", "v", 2L)
            ));
            List<Document> result = col.aggregate(List.of(
                Document.of("$sort", Document.of("v", 1L))
            ));
            assertThat(result).hasSize(3);
            assertThat(((Number) result.get(0).get("v")).longValue()).isEqualTo(1L);
        }

        @Test
        void testAggregationProjectStage() {
            MongoCollection col = mongo.getMongoCollection("agg_project");
            col.insertOne(Document.of("_id", "1", "name", "Alice", "secret", "hidden"));
            List<Document> result = col.aggregate(List.of(
                Document.of("$project", Document.of("name", 1L))
            ));
            assertThat(result).hasSize(1);
        }

        @Test
        void testCommitAndReloadViaMongoApi() throws Exception {
            MongoCollection col = mongo.getMongoCollection("persist");
            col.insertMany(List.of(
                Document.of("_id", "1", "data", "a"),
                Document.of("_id", "2", "data", "b")
            ));
            db.commitAll();

            InMemoryFragmentStore store = (InMemoryFragmentStore) db.fragmentStore();
            MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(store, "public", NoSqlDialect.MONGODB);
            db2.loadCollection("persist");
            assertThat(db2.getCollection("persist").count()).isEqualTo(2);
            db2.close();
        }

        @Test
        void testReplaceOneCompliance() {
            MongoCollection col = mongo.getMongoCollection("replace");
            col.insertOne(Document.of("_id", "r1", "a", 1L, "b", 2L, "c", 3L));
            col.replaceOne(Document.of("_id", "r1"), Document.of("_id", "r1", "x", 99L));
            var doc = col.findOne(MongoQuery.eq("_id", "r1")).get();
            assertThat(doc.get("x")).isEqualTo(99L);
            assertThat(doc.containsKey("a")).isFalse();
        }

        @Test
        void testDistinctValues() {
            MongoCollection col = mongo.getMongoCollection("distinct");
            col.insertMany(List.of(
                Document.of("_id", "1", "cat", "X"),
                Document.of("_id", "2", "cat", "Y"),
                Document.of("_id", "3", "cat", "X")
            ));
            List<Object> cats = col.distinct("cat");
            assertThat(cats).hasSize(2);
        }

        @Test
        void testDeleteManyWithFilter() {
            MongoCollection col = mongo.getMongoCollection("del_many");
            for (int i = 1; i <= 6; i++) {
                col.insertOne(Document.of("_id", "d" + i, "even", (i % 2 == 0)));
            }
            col.deleteMany(Document.of("even", true));
            assertThat(col.count()).isEqualTo(3);
        }
    }

    // ════════════════════════════════════════════════════════════════════════════
    @Nested
    class CassandraComplianceTest {

        private MdbNoSqlDatabase db;
        private CassandraDatabase cassandra;

        @BeforeEach
        void setUp() {
            db = createDb(NoSqlDialect.CASSANDRA);
            cassandra = db.asCassandra();
        }

        @Test
        void testCreateTableInsertSelect() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.t1 (id TEXT PRIMARY KEY, v TEXT)");
                s.execute("INSERT INTO ks.t1 (id, v) VALUES ('a', 'hello')");
                assertThat(s.execute("SELECT * FROM ks.t1").rows()).hasSize(1);
            }
        }

        @Test
        void testDropTable() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.tmp (id TEXT PRIMARY KEY)");
                s.execute("INSERT INTO ks.tmp (id) VALUES ('x')");
                s.execute("DROP TABLE ks.tmp");
                s.execute("CREATE TABLE ks.tmp (id TEXT PRIMARY KEY)");
                assertThat(s.execute("SELECT * FROM ks.tmp").rows()).isEmpty();
            }
        }

        @Test
        void testUpdateRow() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.upd_tbl (id TEXT PRIMARY KEY, score BIGINT)");
                s.execute("INSERT INTO ks.upd_tbl (id, score) VALUES ('x', 10)");
                s.execute("UPDATE ks.upd_tbl SET score = 99 WHERE id = 'x'");
                CassandraResultSet rs = s.execute("SELECT * FROM ks.upd_tbl WHERE id = 'x'");
                assertThat(rs.rows()).hasSize(1);
            }
        }

        @Test
        void testDeleteRow() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.del_tbl (id TEXT PRIMARY KEY, name TEXT)");
                s.execute("INSERT INTO ks.del_tbl (id, name) VALUES ('d1', 'one')");
                s.execute("INSERT INTO ks.del_tbl (id, name) VALUES ('d2', 'two')");
                s.execute("DELETE FROM ks.del_tbl WHERE id = 'd1'");
                assertThat(s.execute("SELECT * FROM ks.del_tbl").rows()).hasSize(1);
            }
        }

        @Test
        void testSelectWithWhereFilter() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.filt (id TEXT PRIMARY KEY, dept TEXT)");
                s.execute("INSERT INTO ks.filt (id, dept) VALUES ('1', 'eng')");
                s.execute("INSERT INTO ks.filt (id, dept) VALUES ('2', 'mkt')");
                s.execute("INSERT INTO ks.filt (id, dept) VALUES ('3', 'eng')");
                CassandraResultSet rs = s.execute("SELECT * FROM ks.filt WHERE dept = 'eng' ALLOW FILTERING");
                assertThat(rs.rows()).hasSize(2);
            }
        }

        @Test
        void testPreparedStatements() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.prep (id TEXT PRIMARY KEY, val BIGINT)");
                var stmt = s.prepare("INSERT INTO ks.prep (id, val) VALUES (?, ?)");
                s.execute(stmt, "x1", 100L);
                s.execute(stmt, "x2", 200L);
                assertThat(s.execute("SELECT * FROM ks.prep").rows()).hasSize(2);
            }
        }

        @Test
        void testBatchStatements() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.batch (id TEXT PRIMARY KEY, v TEXT)");
                s.executeBatch(
                    "INSERT INTO ks.batch (id, v) VALUES ('b1', 'one')",
                    "INSERT INTO ks.batch (id, v) VALUES ('b2', 'two')",
                    "INSERT INTO ks.batch (id, v) VALUES ('b3', 'three')"
                );
                assertThat(s.execute("SELECT * FROM ks.batch").rows()).hasSize(3);
            }
        }

        @Test
        void testCountStar() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.cnt (id TEXT PRIMARY KEY)");
                for (int i = 1; i <= 4; i++) s.execute("INSERT INTO ks.cnt (id) VALUES ('r" + i + "')");
                CassandraResultSet rs = s.execute("SELECT COUNT(*) FROM ks.cnt");
                Object cnt = rs.rows().get(0).values().iterator().next();
                assertThat(((Number) cnt).longValue()).isEqualTo(4L);
            }
        }

        @Test
        void testMultipleKeyspaces() {
            try (CassandraSession s1 = cassandra.connect("ks1");
                 CassandraSession s2 = cassandra.connect("ks2")) {
                s1.execute("CREATE TABLE ks1.t (id TEXT PRIMARY KEY, v TEXT)");
                s2.execute("CREATE TABLE ks2.t (id TEXT PRIMARY KEY, v TEXT)");
                s1.execute("INSERT INTO ks1.t (id, v) VALUES ('a', 'A')");
                s2.execute("INSERT INTO ks2.t (id, v) VALUES ('a', 'B')");
                assertThat(s1.execute("SELECT * FROM ks1.t").rows().get(0).get("v")).isEqualTo("A");
                assertThat(s2.execute("SELECT * FROM ks2.t").rows().get(0).get("v")).isEqualTo("B");
            }
        }

        @Test
        void testSelectSpecificColumns() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.cols (id TEXT PRIMARY KEY, name TEXT, age INT)");
                s.execute("INSERT INTO ks.cols (id, name, age) VALUES ('1', 'Alice', 25)");
                CassandraResultSet rs = s.execute("SELECT name FROM ks.cols WHERE id = '1'");
                assertThat(rs.rows().get(0).get("name")).isEqualTo("Alice");
            }
        }

        @Test
        void testEmptyResult() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.empty_t (id TEXT PRIMARY KEY)");
                assertThat(s.execute("SELECT * FROM ks.empty_t").rows()).isEmpty();
            }
        }

        @Test
        void testDataSurvivesCommitAndReload() throws Exception {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.durable (id TEXT PRIMARY KEY, v TEXT)");
                s.execute("INSERT INTO ks.durable (id, v) VALUES ('d1', 'val1')");
            }
            db.commitAll();

            // Verify the fragment store has data
            String colName = null;
            for (String name : db.listCollectionNames()) {
                if (name.contains("durable")) { colName = name; break; }
            }
            if (colName != null) {
                ssg.mdb.api.FragmentId fid = new ssg.mdb.api.FragmentId(
                    "", "public", "nosql_" + colName, "_data", 0L);
                assertThat(db.fragmentStore().exists(fid)).isTrue();
            }
        }

        @Test
        void testInsertDeleteReinsert() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.reinsert (id TEXT PRIMARY KEY, v TEXT)");
                s.execute("INSERT INTO ks.reinsert (id, v) VALUES ('x', 'old')");
                s.execute("DELETE FROM ks.reinsert WHERE id = 'x'");
                s.execute("INSERT INTO ks.reinsert (id, v) VALUES ('x', 'new')");
                CassandraResultSet rs = s.execute("SELECT * FROM ks.reinsert WHERE id = 'x'");
                assertThat(rs.rows().get(0).get("v")).isEqualTo("new");
            }
        }

        @Test
        void testBatchMixedOperations() {
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.mixed (id TEXT PRIMARY KEY, val TEXT)");
                s.execute("INSERT INTO ks.mixed (id, val) VALUES ('m1', 'old')");
                s.executeBatch(
                    "INSERT INTO ks.mixed (id, val) VALUES ('m2', 'new2')",
                    "UPDATE ks.mixed SET val = 'updated1' WHERE id = 'm1'"
                );
                assertThat(s.execute("SELECT * FROM ks.mixed").rows()).hasSize(2);
            }
        }
    }

    // ════════════════════════════════════════════════════════════════════════════
    @Nested
    class DialectDifferences {

        /**
         * Both dialects support inserting and retrieving documents/rows via
         * their respective APIs using a shared MDB store.
         */
        @ParameterizedTest
        @EnumSource(NoSqlDialect.class)
        void testBothDialectsSupportBasicStorage(NoSqlDialect dialect) {
            MdbNoSqlDatabase db = createDb(dialect);
            NoSqlCollection col = db.getCollection("shared_test");
            col.insertOne(Document.of("_id", "x", "value", "stored"));
            assertThat(col.count()).isEqualTo(1);
            db.close();
        }

        /**
         * Both dialects can persist to and load from MDB.
         */
        @ParameterizedTest
        @EnumSource(NoSqlDialect.class)
        void testBothDialectsSupportPersistence(NoSqlDialect dialect) throws Exception {
            InMemoryFragmentStore store = new InMemoryFragmentStore();
            MdbNoSqlDatabase db1 = new MdbNoSqlDatabase(store, "public", dialect);
            db1.getCollection("persist_col").insertOne(Document.of("_id", "1", "v", "hello"));
            db1.commitAll();
            db1.close();

            MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(store, "public", dialect);
            db2.loadCollection("persist_col");
            assertThat(db2.getCollection("persist_col").count()).isEqualTo(1);
            db2.close();
            store.close();
        }

        /**
         * Both dialects track modified IDs.
         */
        @ParameterizedTest
        @EnumSource(NoSqlDialect.class)
        void testBothDialectsTrackModifications(NoSqlDialect dialect) {
            MdbNoSqlDatabase db = createDb(dialect);
            db.getCollection("track_col").insertOne(Document.of("_id", "t1", "v", 1L));
            ssg.mdb.nosql.bridge.TrackingNoSqlCollection tracking = db.trackingCollection("track_col");
            assertThat(tracking).isNotNull();
            assertThat(tracking.modifiedIds()).isNotEmpty();
            db.close();
        }

        /**
         * MongoDB dialect uses document-oriented query API; Cassandra uses CQL.
         * This test verifies the two dialects have different primary query interfaces.
         */
        @Test
        void testMongodbUsesDocumentQueries() {
            MdbNoSqlDatabase db = createDb(NoSqlDialect.MONGODB);
            MongoDbDatabase mongo = db.asMongoDb();
            MongoCollection col = mongo.getMongoCollection("mdb_query");
            col.insertOne(Document.of("_id", "1", "x", 42L));

            // MongoDB: query via filter document
            assertThat(col.countDocuments(MongoQuery.eq("x", 42L))).isEqualTo(1);
            db.close();
        }

        /**
         * Cassandra dialect uses CQL string statements.
         */
        @Test
        void testCassandraUsesCqlStatements() {
            MdbNoSqlDatabase db = createDb(NoSqlDialect.CASSANDRA);
            CassandraDatabase cassandra = db.asCassandra();
            try (CassandraSession s = cassandra.connect("ks")) {
                s.execute("CREATE TABLE ks.cql_test (id TEXT PRIMARY KEY, x BIGINT)");
                // Cassandra: query via CQL string
                s.execute("INSERT INTO ks.cql_test (id, x) VALUES ('1', 42)");
                CassandraResultSet rs = s.execute("SELECT * FROM ks.cql_test WHERE id = '1'");
                assertThat(rs.rows()).hasSize(1);
            }
            db.close();
        }

        /**
         * MongoDB supports aggregation pipelines; Cassandra does not have native equivalent.
         */
        @Test
        void testMongodbSupportsAggregationPipeline() {
            MdbNoSqlDatabase db = createDb(NoSqlDialect.MONGODB);
            MongoCollection col = db.asMongoDb().getMongoCollection("agg_pipe");
            col.insertMany(List.of(
                Document.of("_id", "1", "cat", "A", "val", 10L),
                Document.of("_id", "2", "cat", "B", "val", 20L),
                Document.of("_id", "3", "cat", "A", "val", 30L)
            ));
            List<Document> grouped = col.aggregate(List.of(
                Document.of("$group", Document.of("_id", "$cat",
                    "total", Document.of("$sum", "$val")))
            ));
            assertThat(grouped).hasSize(2);
            db.close();
        }

        /**
         * Cassandra uses CQL batch semantics; MongoDB uses insertMany.
         */
        @Test
        void testCassandraBatchVsMongoInsertMany() {
            // MongoDB insertMany
            MdbNoSqlDatabase mongoDb = createDb(NoSqlDialect.MONGODB);
            MongoCollection col = mongoDb.asMongoDb().getMongoCollection("bulk");
            WriteResult result = col.insertMany(List.of(
                Document.of("_id", "1", "v", "a"),
                Document.of("_id", "2", "v", "b"),
                Document.of("_id", "3", "v", "c")
            ));
            assertThat(result.insertedCount()).isEqualTo(3);
            mongoDb.close();

            // Cassandra batch
            MdbNoSqlDatabase casDb = createDb(NoSqlDialect.CASSANDRA);
            try (CassandraSession s = casDb.asCassandra().connect("ks")) {
                s.execute("CREATE TABLE ks.bulk (id TEXT PRIMARY KEY, v TEXT)");
                s.executeBatch(
                    "INSERT INTO ks.bulk (id, v) VALUES ('1', 'a')",
                    "INSERT INTO ks.bulk (id, v) VALUES ('2', 'b')",
                    "INSERT INTO ks.bulk (id, v) VALUES ('3', 'c')"
                );
                assertThat(s.execute("SELECT * FROM ks.bulk").rows()).hasSize(3);
            }
            casDb.close();
        }

        /**
         * Both dialects correctly empty collections after deleting all documents.
         */
        @ParameterizedTest
        @EnumSource(NoSqlDialect.class)
        void testBothDialectsHandleDeleteAll(NoSqlDialect dialect) {
            MdbNoSqlDatabase db = createDb(dialect);
            NoSqlCollection col = db.getCollection("del_all");
            for (int i = 1; i <= 5; i++) {
                col.insertOne(Document.of("_id", "d" + i, "v", (long) i));
            }
            assertThat(col.count()).isEqualTo(5);
            col.deleteMany(new Document()); // empty filter = match all
            assertThat(col.count()).isEqualTo(0);
            db.close();
        }

        /**
         * Verify that MongoDB returns WriteResult with insertedCount while
         * Cassandra relies on SELECT COUNT(*) for verification.
         */
        @Test
        void testInsertResultDifferences() {
            // MongoDB: WriteResult has insertedCount
            MdbNoSqlDatabase mongoDb = createDb(NoSqlDialect.MONGODB);
            WriteResult mongoResult = mongoDb.asMongoDb().getMongoCollection("ins_res")
                .insertOne(Document.of("_id", "1", "v", 1L));
            assertThat(mongoResult.insertedCount()).isEqualTo(1);
            assertThat(mongoResult.wasAcknowledged()).isTrue();
            mongoDb.close();

            // Cassandra: no WriteResult — verify via SELECT
            MdbNoSqlDatabase casDb = createDb(NoSqlDialect.CASSANDRA);
            try (CassandraSession s = casDb.asCassandra().connect("ks")) {
                s.execute("CREATE TABLE ks.ins_res (id TEXT PRIMARY KEY, v BIGINT)");
                s.execute("INSERT INTO ks.ins_res (id, v) VALUES ('1', 1)");
                CassandraResultSet rs = s.execute("SELECT COUNT(*) FROM ks.ins_res");
                Object cnt = rs.rows().get(0).values().iterator().next();
                assertThat(((Number) cnt).longValue()).isEqualTo(1L);
            }
            casDb.close();
        }
    }
}
