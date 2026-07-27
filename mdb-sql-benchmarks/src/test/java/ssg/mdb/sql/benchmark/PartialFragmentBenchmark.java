package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;

/**
 * Benchmarks measuring the throughput impact of partial vs full fragment writes
 * under sparse and dense update patterns.
 *
 * <p>These benchmarks quantify the behaviour described in the partial fragment
 * feature: when fewer than 25 % of rows in a fragment are modified,
 * {@link ssg.mdb.api.PartialFragmentDecider#preferPartial} returns {@code true}
 * and the bridge logs the recommendation.  Actual {@code .pfrag} encoding requires
 * a future {@code RowStore.writePartialFragment()} injection point (see TODO in
 * {@link ssg.mdb.sql.bridge.TrackingTable#analysePartialFragments()}).
 *
 * <h2>Scenarios</h2>
 * <ul>
 *   <li>{@code benchmarkSparseUpdate} — 1 % of 10,000 rows updated (partial path)</li>
 *   <li>{@code benchmarkDenseUpdate}  — 60 % of 10,000 rows updated (full path)</li>
 *   <li>{@code benchmarkSparseDelete} — 2 % of 10,000 rows deleted</li>
 *   <li>{@code benchmarkFragmentMerge} — repeated sparse updates simulating merge cost</li>
 * </ul>
 */
class PartialFragmentBenchmark extends BenchmarkBase {

    private static final int TABLE_ROWS = 10_000;

    @BeforeEach
    void init() throws Exception { setup(); }

    @AfterEach
    void done() {}

    // -----------------------------------------------------------------------
    // Sparse update: 1 % of rows (100 / 10,000)
    // -----------------------------------------------------------------------

    @Test
    void benchmarkSparseUpdate() throws Exception {
        System.out.println("\n=== Partial Fragment: Sparse Update (1 % of " + TABLE_ROWS + " rows) ===");
        setup();
        try (MdbDialectDatabase db = oltpPg()) {
            exec(db, "CREATE TABLE pfrag_sparse (id INTEGER NOT NULL, val VARCHAR(60), score DOUBLE)");

            // Populate
            JfrSnapshot populate = runWithJfr(() -> {
                for (int i = 1; i <= TABLE_ROWS; i++) {
                    exec(db, "INSERT INTO pfrag_sparse (id, val, score) VALUES ("
                            + i + ", 'row-" + i + "', " + (i * 1.1) + ")");
                }
            });
            printResult("Sparse INSERT populate", TABLE_ROWS, populate.elapsedMs(), populate);

            // Sparse update: 100 rows = 1 %
            int sparseCount = TABLE_ROWS / 100;
            JfrSnapshot sparseUpdate = runWithJfr(() -> {
                for (int i = 1; i <= sparseCount; i++) {
                    exec(db, "UPDATE pfrag_sparse SET val = 'sparse-upd-" + i
                            + "', score = -1.0 WHERE id = " + (i * 100));
                }
            });
            record("Partial-Fragment", "sparse-update", sparseCount, "UPDATE", sparseUpdate.elapsedMs(), sparseUpdate);
            printResult("Sparse UPDATE (" + sparseCount + " rows, 1 %)", TABLE_ROWS, sparseUpdate.elapsedMs(), sparseUpdate);

            long throughput = sparseCount * 1000L / Math.max(1, sparseUpdate.elapsedMs());
            System.out.printf("  → Sparse update throughput: %,d rows/s%n", throughput);
        }
    }

    // -----------------------------------------------------------------------
    // Dense update: 60 % of rows (6,000 / 10,000) — full fragment path
    // -----------------------------------------------------------------------

    @Test
    void benchmarkDenseUpdate() throws Exception {
        System.out.println("\n=== Partial Fragment: Dense Update (60 % of " + TABLE_ROWS + " rows) ===");
        setup();
        try (MdbDialectDatabase db = oltpPg()) {
            exec(db, "CREATE TABLE pfrag_dense (id INTEGER NOT NULL, val VARCHAR(60), score DOUBLE)");

            // Populate
            JfrSnapshot populate = runWithJfr(() -> {
                for (int i = 1; i <= TABLE_ROWS; i++) {
                    exec(db, "INSERT INTO pfrag_dense (id, val, score) VALUES ("
                            + i + ", 'row-" + i + "', " + (i * 2.2) + ")");
                }
            });
            printResult("Dense INSERT populate", TABLE_ROWS, populate.elapsedMs(), populate);

            // Dense update: 6,000 rows = 60 %
            int denseCount = (TABLE_ROWS * 60) / 100;
            JfrSnapshot denseUpdate = runWithJfr(() -> {
                for (int i = 1; i <= denseCount; i++) {
                    exec(db, "UPDATE pfrag_dense SET val = 'dense-upd-" + i
                            + "', score = -2.0 WHERE id = " + i);
                }
            });
            record("Partial-Fragment", "dense-update", denseCount, "UPDATE", denseUpdate.elapsedMs(), denseUpdate);
            printResult("Dense UPDATE (" + denseCount + " rows, 60 %)", TABLE_ROWS, denseUpdate.elapsedMs(), denseUpdate);

            long throughput = denseCount * 1000L / Math.max(1, denseUpdate.elapsedMs());
            System.out.printf("  → Dense update throughput:  %,d rows/s%n", throughput);
        }
    }

    // -----------------------------------------------------------------------
    // Sparse delete: 2 % of rows (200 / 10,000)
    // -----------------------------------------------------------------------

    @Test
    void benchmarkSparseDelete() throws Exception {
        System.out.println("\n=== Partial Fragment: Sparse Delete (2 % of " + TABLE_ROWS + " rows) ===");
        setup();
        try (MdbDialectDatabase db = oltpPg()) {
            exec(db, "CREATE TABLE pfrag_del (id INTEGER NOT NULL, label VARCHAR(40))");

            // Populate
            JfrSnapshot populate = runWithJfr(() -> {
                for (int i = 1; i <= TABLE_ROWS; i++) {
                    exec(db, "INSERT INTO pfrag_del (id, label) VALUES (" + i + ", 'label-" + i + "')");
                }
            });
            printResult("Sparse Delete INSERT populate", TABLE_ROWS, populate.elapsedMs(), populate);

            // Sparse delete: 200 rows = 2 %
            int deleteCount = TABLE_ROWS / 50;
            JfrSnapshot sparseDelete = runWithJfr(() -> {
                for (int i = 1; i <= deleteCount; i++) {
                    exec(db, "DELETE FROM pfrag_del WHERE id = " + (i * 50));
                }
            });
            record("Partial-Fragment", "sparse-delete", deleteCount, "DELETE", sparseDelete.elapsedMs(), sparseDelete);
            printResult("Sparse DELETE (" + deleteCount + " rows, 2 %)", TABLE_ROWS, sparseDelete.elapsedMs(), sparseDelete);

            long throughput = deleteCount * 1000L / Math.max(1, sparseDelete.elapsedMs());
            System.out.printf("  → Sparse delete throughput: %,d rows/s%n", throughput);

            // Verify count
            long remaining = rowCount(db, "SELECT * FROM pfrag_del");
            System.out.printf("  → Remaining rows after delete: %d (expected %d)%n",
                    remaining, TABLE_ROWS - deleteCount);
        }
    }

    // -----------------------------------------------------------------------
    // Fragment merge: repeated sparse update rounds simulating partial delta cost
    // -----------------------------------------------------------------------

    @Test
    void benchmarkFragmentMerge() throws Exception {
        System.out.println("\n=== Partial Fragment: Fragment Merge (5 rounds × 1 % sparse) ===");
        setup();
        try (MdbDialectDatabase db = oltpPg()) {
            exec(db, "CREATE TABLE pfrag_merge (id INTEGER NOT NULL, round INTEGER, val VARCHAR(40))");

            // Populate
            JfrSnapshot populate = runWithJfr(() -> {
                for (int i = 1; i <= TABLE_ROWS; i++) {
                    exec(db, "INSERT INTO pfrag_merge (id, round, val) VALUES (" + i + ", 0, 'init')");
                }
            });
            printResult("Merge INSERT populate", TABLE_ROWS, populate.elapsedMs(), populate);

            // 5 rounds of sparse update — each modifies 1 % (100 rows)
            int rounds = 5;
            int perRound = TABLE_ROWS / 100;
            long totalMs = 0;
            for (int r = 1; r <= rounds; r++) {
                int roundFinal = r;
                JfrSnapshot roundSnap = runWithJfr(() -> {
                    int offset = (roundFinal - 1) * perRound;
                    for (int i = 1; i <= perRound; i++) {
                        int rowId = (offset + i) % TABLE_ROWS + 1;
                        exec(db, "UPDATE pfrag_merge SET round = " + roundFinal
                                + ", val = 'round-" + roundFinal + "-row-" + i + "' WHERE id = " + rowId);
                    }
                });
                totalMs += roundSnap.elapsedMs();
                printResult("Merge round " + r + " (" + perRound + " rows)", TABLE_ROWS,
                        roundSnap.elapsedMs(), roundSnap);
            }

            record("Partial-Fragment", "fragment-merge", rounds * perRound, "MERGE", totalMs / rounds, null);
            System.out.printf("  → Average merge round time: %d ms (%d rounds × %d rows)%n",
                    totalMs / rounds, rounds, perRound);
        }
    }

    // ---- Override record to handle null JfrSnapshot in merge benchmark ----
    @Override
    protected void record(String scenario, String engine, int rows, String op,
                          long medianMs, JfrSnapshot jfr) {
        if (jfr != null) {
            super.record(scenario, engine, rows, op, medianMs, jfr);
        } else {
            ALL_RESULTS.add(new BenchmarkResult(scenario, engine, rows, op, medianMs,
                    new JfrSnapshot(medianMs, 0, 0, 0, 0, 0, 0, 0, 0)));
        }
    }
}
