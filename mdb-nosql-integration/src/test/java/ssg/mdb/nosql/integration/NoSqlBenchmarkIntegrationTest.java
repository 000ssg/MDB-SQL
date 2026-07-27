package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.Test;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.mongodb.MongoCollection;
import ssg.pex.nosql.dialects.mongodb.MongoQuery;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Benchmark integration tests for MDB-backed NoSQL.
 *
 * <p>These tests measure throughput for common operations and print results to stdout.
 * They assert correctness (counts, results) while also reporting timing.
 */
class NoSqlBenchmarkIntegrationTest {

    private static final int K10 = 10_000;

    private static MdbNoSqlDatabase newDb() {
        return new MdbNoSqlDatabase(new InMemoryFragmentStore(), "public", NoSqlDialect.MONGODB);
    }

    @Test
    void benchmarkInsert10kDocumentsViaMdbBackedMongo() {
        MdbNoSqlDatabase db = newDb();
        MongoCollection col = db.asMongoDb().getMongoCollection("bench_insert");

        List<Document> docs = new ArrayList<>(K10);
        for (int i = 0; i < K10; i++) {
            docs.add(Document.of("_id", "doc" + i, "value", (long) i, "tag", i % 10 == 0 ? "special" : "normal"));
        }

        long start = System.currentTimeMillis();
        col.insertMany(docs);
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] insertMany(%d docs): %d ms%n", K10, elapsed);
        assertThat(col.count()).isEqualTo(K10);
    }

    @Test
    void benchmarkFilterQueryOnMdbBackedCollection() {
        MdbNoSqlDatabase db = newDb();
        MongoCollection col = db.asMongoDb().getMongoCollection("bench_filter");

        List<Document> docs = new ArrayList<>(K10);
        for (int i = 0; i < K10; i++) {
            docs.add(Document.of("_id", "d" + i, "score", (long) i, "active", i % 2 == 0));
        }
        col.insertMany(docs);

        long start = System.currentTimeMillis();
        long count = col.countDocuments(MongoQuery.gte("score", (long)(K10 / 2)));
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] countDocuments(score >= %d): count=%d in %d ms%n",
            K10 / 2, count, elapsed);
        assertThat(count).isEqualTo(K10 / 2);
    }

    @Test
    void benchmarkAggregationOnMdbBackedCollection() {
        MdbNoSqlDatabase db = newDb();
        MongoCollection col = db.asMongoDb().getMongoCollection("bench_agg");

        List<Document> docs = new ArrayList<>(K10);
        for (int i = 0; i < K10; i++) {
            docs.add(Document.of("_id", "a" + i, "category", "cat" + (i % 5), "amount", (long) i));
        }
        col.insertMany(docs);

        long start = System.currentTimeMillis();
        List<Document> result = col.aggregate(List.of(
            Document.of("$group", Document.of("_id", "$category",
                "total", Document.of("$sum", "$amount")))
        ));
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] aggregate($group by category, 5 buckets of %d docs): %d ms%n",
            K10 / 5, elapsed);
        assertThat(result).hasSize(5);
    }

    @Test
    void benchmarkCommitAllForSmallCollection() {
        MdbNoSqlDatabase db = newDb();
        NoSqlCollection col = db.getCollection("bench_commit_small");

        for (int i = 0; i < 100; i++) {
            col.insertOne(Document.of("_id", "s" + i, "v", (long) i));
        }

        long start = System.currentTimeMillis();
        db.commitAll();
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] commitAll(100 docs): %d ms%n", elapsed);
        assertThat(col.count()).isEqualTo(100);
        db.close();
    }

    @Test
    void benchmarkCommitAllForMediumCollection() {
        MdbNoSqlDatabase db = newDb();
        NoSqlCollection col = db.getCollection("bench_commit_medium");

        List<Document> docs = new ArrayList<>(K10);
        for (int i = 0; i < K10; i++) {
            docs.add(Document.of("_id", "m" + i, "data", "some text payload " + i));
        }
        col.insertMany(docs);

        long start = System.currentTimeMillis();
        db.commitAll();
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] commitAll(%d docs): %d ms%n", K10, elapsed);
        assertThat(col.count()).isEqualTo(K10);
        db.close();
    }

    @Test
    void benchmarkCommitAllForLargeCollection() {
        MdbNoSqlDatabase db = newDb();
        NoSqlCollection col = db.getCollection("bench_commit_large");

        int size = 50_000;
        List<Document> docs = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            docs.add(Document.of("_id", "l" + i, "v", (long) i, "name", "item_" + i));
        }
        col.insertMany(docs);

        long start = System.currentTimeMillis();
        db.commitAll();
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] commitAll(%d docs): %d ms%n", size, elapsed);
        assertThat(col.count()).isEqualTo(size);
        db.close();
    }

    @Test
    void benchmarkPartialSaveVsFullSave() throws Exception {
        InMemoryFragmentStore store = new InMemoryFragmentStore();
        int totalDocs = K10;
        int modifyCount = (int)(totalDocs * 0.10); // 10% — below 25% threshold

        // Full save (all docs new)
        MdbNoSqlDatabase db1 = new MdbNoSqlDatabase(store, "public", NoSqlDialect.MONGODB);
        NoSqlCollection col1 = db1.getCollection("partial_bench");
        List<Document> docs = new ArrayList<>(totalDocs);
        for (int i = 0; i < totalDocs; i++) {
            docs.add(Document.of("_id", "p" + i, "v", (long) i));
        }
        col1.insertMany(docs);

        long fullStart = System.currentTimeMillis();
        db1.commitAll();
        long fullElapsed = System.currentTimeMillis() - fullStart;
        db1.close();

        // "Partial" scenario: reload and modify only 10%
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(store, "public", NoSqlDialect.MONGODB);
        db2.loadCollection("partial_bench");

        // Modify 10% of docs
        for (int i = 0; i < modifyCount; i++) {
            db2.getCollection("partial_bench").updateOne(
                Document.of("_id", "p" + i),
                Document.of("$set", Document.of("v", (long)(i + 1_000_000)))
            );
        }

        // Check partial decision
        ssg.mdb.nosql.bridge.TrackingNoSqlCollection tracking =
            db2.trackingCollection("partial_bench");
        boolean preferPartial = tracking.analysePartialFragments();
        System.out.printf("[BENCH] partial=%s modifiedCount=%d totalDocs=%d%n",
            preferPartial, modifyCount, totalDocs);

        long partialStart = System.currentTimeMillis();
        db2.commitAll();
        long partialElapsed = System.currentTimeMillis() - partialStart;
        db2.close();

        System.out.printf("[BENCH] Full save (%d docs): %d ms | Modified save (%d docs changed): %d ms%n",
            totalDocs, fullElapsed, modifyCount, partialElapsed);

        // Partial threshold check: 10% < 25%, so preferPartial should be true
        assertThat(preferPartial).isTrue();
        store.close();
    }

    @Test
    void benchmarkReadAfterWriteRoundTrip() throws Exception {
        InMemoryFragmentStore store = new InMemoryFragmentStore();
        int size = 5_000;

        MdbNoSqlDatabase db1 = new MdbNoSqlDatabase(store, "public", NoSqlDialect.MONGODB);
        NoSqlCollection col1 = db1.getCollection("rw_bench");
        List<Document> docs = new ArrayList<>(size);
        for (int i = 0; i < size; i++) docs.add(Document.of("_id", "rw" + i, "v", (long) i));
        col1.insertMany(docs);
        db1.commitAll();
        db1.close();

        long start = System.currentTimeMillis();
        MdbNoSqlDatabase db2 = new MdbNoSqlDatabase(store, "public", NoSqlDialect.MONGODB);
        db2.loadCollection("rw_bench");
        long loadElapsed = System.currentTimeMillis() - start;

        assertThat(db2.getCollection("rw_bench").count()).isEqualTo(size);
        System.out.printf("[BENCH] load(%d docs) from MDB: %d ms%n", size, loadElapsed);
        db2.close();
        store.close();
    }

    @Test
    void benchmarkMultipleCollectionsCommitAll() {
        MdbNoSqlDatabase db = newDb();
        int colCount = 10;
        int docsPerCol = 500;

        for (int c = 0; c < colCount; c++) {
            NoSqlCollection col = db.getCollection("multicol_" + c);
            List<Document> docs = new ArrayList<>(docsPerCol);
            for (int i = 0; i < docsPerCol; i++) {
                docs.add(Document.of("_id", "d" + i, "v", (long)(c * docsPerCol + i)));
            }
            col.insertMany(docs);
        }

        long start = System.currentTimeMillis();
        db.commitAll();
        long elapsed = System.currentTimeMillis() - start;

        System.out.printf("[BENCH] commitAll(%d collections × %d docs = %d total): %d ms%n",
            colCount, docsPerCol, colCount * docsPerCol, elapsed);

        for (int c = 0; c < colCount; c++) {
            assertThat(db.getCollection("multicol_" + c).count()).isEqualTo(docsPerCol);
        }
        db.close();
    }
}
