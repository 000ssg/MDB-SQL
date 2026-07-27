package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Benchmarks comparing individual {@code execute()} INSERTs against
 * {@code executeBatch(Stream)} for MEDIUM and LARGE row counts.
 * Also benchmarks hash-join over two large tables on an indexed NOT NULL column.
 */
class BatchInsertBenchmark extends BenchmarkBase {

    @BeforeEach
    void init() throws Exception { setup(); }

    @AfterEach
    void done() {}

    // ---- executeBatch vs individual execute --------------------------------

    @Test
    void benchmarkBatchInsert() throws Exception {
        System.out.println("\n=== Benchmark: executeBatch(Stream) vs individual execute() ===");

        for (int rows : new int[]{MEDIUM, LARGE}) {
            // -- Individual execute --
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                exec(db, "CREATE TABLE bi_single (id INTEGER NOT NULL, name VARCHAR(100) NOT NULL, val DOUBLE)");
                JfrSnapshot single = runWithJfr(() -> {
                    for (int i = 1; i <= rows; i++) {
                        exec(db, "INSERT INTO bi_single (id, name, val) VALUES ("
                                + i + ", 'item-" + i + "', " + (i * 1.5) + ")");
                    }
                });
                record("BatchInsert", "individual-execute", rows, "INSERT", single.elapsedMs(), single);
                printResult("Individual execute() INSERT", rows, single.elapsedMs(), single);
            }

            // -- executeBatch(Stream) --
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                exec(db, "CREATE TABLE bi_batch (id INTEGER NOT NULL, name VARCHAR(100) NOT NULL, val DOUBLE)");
                String template = "INSERT INTO bi_batch (id, name, val) VALUES (?, ?, ?)";
                JfrSnapshot batch = runWithJfr(() -> {
                    Stream<Object[]> rowStream = Stream.iterate(1, i -> i + 1)
                            .limit(rows)
                            .map(i -> new Object[]{i, "item-" + i, i * 1.5});
                    db.mdbDatabase().executeBatch(template, rowStream);
                });
                record("BatchInsert", "executeBatch-stream", rows, "INSERT", batch.elapsedMs(), batch);
                printResult("executeBatch(Stream) INSERT", rows, batch.elapsedMs(), batch);
            }

            System.out.printf("  rows=%-6d  speedup=approx%n", rows);
        }
    }

    // ---- Hash-join large ---------------------------------------------------

    @Test
    void benchmarkHashJoinLarge() throws Exception {
        System.out.println("\n=== Benchmark: Hash-join two 5000-row tables on NOT NULL column ===");

        setup();
        try (MdbDialectDatabase db = oltpPg()) {
            exec(db, "CREATE TABLE hj_products (id INTEGER NOT NULL, name VARCHAR(100), category VARCHAR(50), price DOUBLE)");
            exec(db, "CREATE TABLE hj_orders (id INTEGER NOT NULL, product_id INTEGER NOT NULL, qty INTEGER, total DOUBLE)");

            // Populate via executeBatch for speed
            String prodTpl = "INSERT INTO hj_products (id, name, category, price) VALUES (?, ?, ?, ?)";
            String[] cats = {"Electronics", "Clothing", "Books", "Food", "Sports"};
            List<Object[]> prods = new ArrayList<>();
            for (int i = 1; i <= 5000; i++) {
                prods.add(new Object[]{i, "Product-" + i, cats[i % cats.length], 10.0 + (i % 990)});
            }
            db.mdbDatabase().executeBatch(prodTpl, prods);

            String ordTpl = "INSERT INTO hj_orders (id, product_id, qty, total) VALUES (?, ?, ?, ?)";
            List<Object[]> ords = new ArrayList<>();
            for (int i = 1; i <= 5000; i++) {
                int pid = (i % 2500) + 1;
                ords.add(new Object[]{i, pid, (i % 10) + 1, (i % 10 + 1) * 15.0});
            }
            db.mdbDatabase().executeBatch(ordTpl, ords);

            // Benchmark join query
            JfrSnapshot join = runWithJfr(() ->
                    rowCount(db, """
                        SELECT p.name, p.category, o.qty, o.total
                        FROM hj_products p, hj_orders o
                        WHERE p.id = o.product_id
                        LIMIT 500
                        """));
            record("HashJoinLarge", "oltp-pg", 5000, "JOIN", join.elapsedMs(), join);
            printResult("Hash-join 5k×5k (LIMIT 500)", 5000, join.elapsedMs(), join);

            // Benchmark index-assisted lookup
            JfrSnapshot idxLookup = runWithJfr(() ->
                    rowCount(db, "SELECT * FROM hj_products WHERE id = 1234"));
            record("HashJoinLarge", "oltp-pg", 5000, "INDEX-LOOKUP", idxLookup.elapsedMs(), idxLookup);
            printResult("Hash-index lookup by NOT NULL id", 5000, idxLookup.elapsedMs(), idxLookup);
        }
    }
}
