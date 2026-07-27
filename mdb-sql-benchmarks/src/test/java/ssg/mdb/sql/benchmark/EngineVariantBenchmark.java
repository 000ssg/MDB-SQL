package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.mdb.sql.bridge.OlapMdbDatabase;

/**
 * Compares OLTP-PG, OLAP, and Streaming engine variants across
 * small / medium / large row counts for INSERT, SELECT, and aggregate workloads.
 */
class EngineVariantBenchmark extends BenchmarkBase {

    @BeforeEach
    void init() throws Exception { setup(); }

    @AfterEach
    void done() {}

    // ---- OLTP-PostgreSQL ----

    @Test
    void oltpPostgresql() throws Exception {
        System.out.println("\n=== Engine Variant: OLTP (PostgreSQL) ===");

        for (int rows : new int[]{SMALL, MEDIUM, LARGE}) {
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                createSchema(db);

                JfrSnapshot ins = runWithJfr(() -> insertProducts(db, rows));
                record("OLTP-PG", "oltp-pg", rows, "INSERT", ins.elapsedMs(), ins);
                printResult("OLTP-PG INSERT products", rows, ins.elapsedMs(), ins);

                JfrSnapshot sel = runWithJfr(() -> rowCount(db, "SELECT * FROM products"));
                record("OLTP-PG", "oltp-pg", rows, "SELECT *", sel.elapsedMs(), sel);
                printResult("OLTP-PG SELECT *", rows, sel.elapsedMs(), sel);

                JfrSnapshot filt = runWithJfr(() ->
                        rowCount(db, "SELECT * FROM products WHERE category = 'Electronics' AND price > 100"));
                record("OLTP-PG", "oltp-pg", rows, "SELECT WHERE", filt.elapsedMs(), filt);
                printResult("OLTP-PG SELECT WHERE", rows, filt.elapsedMs(), filt);

                JfrSnapshot grp = runWithJfr(() ->
                        rowCount(db, "SELECT category, COUNT(*) AS cnt, AVG(price) AS avg_price FROM products GROUP BY category"));
                record("OLTP-PG", "oltp-pg", rows, "GROUP BY", grp.elapsedMs(), grp);
                printResult("OLTP-PG GROUP BY", rows, grp.elapsedMs(), grp);

                insertOrders(db, rows);
                JfrSnapshot join = runWithJfr(() ->
                        rowCount(db, "SELECT p.name, p.category, o.qty, o.total FROM products p, orders o WHERE p.id = o.product_id LIMIT 100"));
                record("OLTP-PG", "oltp-pg", rows, "JOIN", join.elapsedMs(), join);
                printResult("OLTP-PG JOIN (LIMIT 100)", rows, join.elapsedMs(), join);
            }
        }
    }

    // ---- OLAP ----

    @Test
    void benchmarkOlap() throws Exception {
        System.out.println("\n=== Engine Variant: OLAP ===");

        for (int rows : new int[]{SMALL, MEDIUM, LARGE}) {
            setup();
            try (OlapMdbDatabase db = olapEngine()) {
                createSchema(db);
                insertProducts(db, rows);
                insertOrders(db, rows);

                try {
                    JfrSnapshot cte = runWithJfr(() ->
                            rowCount(db, """
                                WITH cat_totals AS (
                                    SELECT category, SUM(price) AS total_price, COUNT(*) AS cnt
                                    FROM products
                                    GROUP BY category
                                )
                                SELECT category, total_price, cnt FROM cat_totals ORDER BY total_price DESC
                                """));
                    record("OLAP", "olap", rows, "CTE", cte.elapsedMs(), cte);
                    printResult("OLAP CTE category totals", rows, cte.elapsedMs(), cte);
                } catch (Exception e) {
                    System.out.println("  [SKIP] OLAP CTE rows=" + rows + ": " + e.getMessage());
                }

                try {
                    JfrSnapshot win = runWithJfr(() ->
                            rowCount(db, "SELECT name, category, price, ROW_NUMBER() OVER (ORDER BY price DESC) AS price_rank FROM products"));
                    record("OLAP", "olap", rows, "WINDOW", win.elapsedMs(), win);
                    printResult("OLAP WINDOW ROW_NUMBER", rows, win.elapsedMs(), win);
                } catch (Exception e) {
                    System.out.println("  [SKIP] OLAP WINDOW rows=" + rows + ": " + e.getMessage());
                }

                try {
                    JfrSnapshot rollup = runWithJfr(() ->
                            rowCount(db, "SELECT region, SUM(total) AS total_sales, COUNT(*) AS order_cnt FROM orders GROUP BY ROLLUP(region)"));
                    record("OLAP", "olap", rows, "ROLLUP", rollup.elapsedMs(), rollup);
                    printResult("OLAP GROUP BY ROLLUP", rows, rollup.elapsedMs(), rollup);
                } catch (Exception e) {
                    System.out.println("  [SKIP] OLAP ROLLUP rows=" + rows + ": " + e.getMessage());
                }
            }
        }
    }

    // ---- Streaming ----

    @Test
    void streamingInsertThroughput() throws Exception {
        System.out.println("\n=== Engine Variant: Streaming (insert throughput) ===");

        for (int rows : new int[]{SMALL, MEDIUM, LARGE}) {
            setup();
            try (var db = ssg.mdb.sql.bridge.DialectEngineFactory.streaming(
                    fragmentStore, descriptorStore, null, tempDir, "stream")) {
                db.execute("CREATE TABLE events (id INTEGER NOT NULL, kind VARCHAR(30), value DOUBLE, ts INTEGER)");

                JfrSnapshot ins = runWithJfr(() -> {
                    for (int i = 1; i <= rows; i++) {
                        db.execute("INSERT INTO events (id, kind, value, ts) VALUES ("
                                + i + ", 'click', " + (i * 0.5) + ", " + i + ")");
                    }
                });
                record("Streaming", "streaming", rows, "INSERT", ins.elapsedMs(), ins);
                printResult("Streaming INSERT events", rows, ins.elapsedMs(), ins);

                JfrSnapshot sel = runWithJfr(() ->
                        rowCount(db, "SELECT * FROM events WHERE kind = 'click' AND value > 100"));
                record("Streaming", "streaming", rows, "SELECT WHERE", sel.elapsedMs(), sel);
                printResult("Streaming SELECT WHERE", rows, sel.elapsedMs(), sel);
            }
        }
    }
}
