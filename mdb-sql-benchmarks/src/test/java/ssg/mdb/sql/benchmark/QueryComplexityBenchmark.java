package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.mdb.sql.bridge.OlapMdbDatabase;

/**
 * Benchmarks query complexity on a fixed dataset.
 * Tests simple scans → filtered scans → aggregations → joins → CTEs → window functions.
 * Uses MEDIUM row count (2000 rows) so all query types complete quickly but with
 * measurable performance differences.
 */
class QueryComplexityBenchmark extends BenchmarkBase {

    private static final int FIXED_ROWS = MEDIUM;
    private static final int QUERY_ITERATIONS = 5;

    @BeforeEach
    void init() throws Exception { setup(); }

    @Test
    void queryComplexityOltp() throws Exception {
        System.out.println("\n=== Query Complexity: OLTP (PostgreSQL, " + FIXED_ROWS + " rows) ===");

        try (MdbDialectDatabase db = oltpPg()) {
            createSchema(db);
            insertProducts(db, FIXED_ROWS);
            insertOrders(db, FIXED_ROWS);

            measure(db, "Q1 Full scan",
                    "SELECT * FROM products",
                    QUERY_ITERATIONS);

            measure(db, "Q2 Filtered scan (=)",
                    "SELECT * FROM products WHERE category = 'Electronics'",
                    QUERY_ITERATIONS);

            measure(db, "Q3 Filtered scan (range)",
                    "SELECT * FROM products WHERE price > 100 AND price < 500",
                    QUERY_ITERATIONS);

            measure(db, "Q4 COUNT aggregate",
                    "SELECT COUNT(*) AS cnt FROM products",
                    QUERY_ITERATIONS);

            measure(db, "Q5 GROUP BY + COUNT + AVG",
                    "SELECT category, COUNT(*) AS cnt, AVG(price) AS avg_price FROM products GROUP BY category",
                    QUERY_ITERATIONS);

            measure(db, "Q6 GROUP BY + SUM + ORDER BY",
                    "SELECT category, SUM(stock) AS total_stock FROM products GROUP BY category ORDER BY total_stock DESC",
                    QUERY_ITERATIONS);

            // Q7: equi-join — streaming cross-join filters inline, only matching rows kept
            measure(db, "Q7 Equi-join (2k×2k, LIMIT 50)",
                    "SELECT p.name, o.qty, o.total FROM products p, orders o WHERE p.id = o.product_id LIMIT 50",
                    QUERY_ITERATIONS);

            measure(db, "Q8 Multi-filter + ORDER BY + LIMIT",
                    "SELECT name, price, stock FROM products WHERE category IN ('Electronics', 'Books') AND stock > 50 ORDER BY price DESC LIMIT 20",
                    QUERY_ITERATIONS);

            measure(db, "Q9 Subquery in WHERE",
                    "SELECT * FROM products WHERE price > (SELECT AVG(price) FROM products)",
                    QUERY_ITERATIONS);
        }
    }

    @Test
    void queryComplexityOlap() throws Exception {
        System.out.println("\n=== Query Complexity: OLAP (" + FIXED_ROWS + " rows) ===");

        try (OlapMdbDatabase db = olapEngine()) {
            createSchema(db);
            insertProducts(db, FIXED_ROWS);
            insertOrders(db, FIXED_ROWS);

            measure(db, "Q10 CTE (single)",
                    """
                    WITH cat_avg AS (
                        SELECT category, AVG(price) AS avg_price FROM products GROUP BY category
                    )
                    SELECT category, avg_price FROM cat_avg ORDER BY avg_price DESC
                    """, QUERY_ITERATIONS);

            measure(db, "Q11 CTE (chained, 2 CTEs)",
                    """
                    WITH cat_totals AS (
                        SELECT category, SUM(price) AS total FROM products GROUP BY category
                    ),
                    top_cats AS (
                        SELECT category FROM cat_totals WHERE total > 1000
                    )
                    SELECT p.name, p.price FROM products p, top_cats t WHERE p.category = t.category LIMIT 50
                    """, QUERY_ITERATIONS);

            measure(db, "Q12 Window ROW_NUMBER",
                    "SELECT name, price, ROW_NUMBER() OVER (ORDER BY price DESC) AS rn FROM products",
                    QUERY_ITERATIONS);

            measure(db, "Q13 Window RANK by partition",
                    "SELECT name, category, price, RANK() OVER (ORDER BY price DESC) AS price_rank FROM products",
                    QUERY_ITERATIONS);

            measure(db, "Q14 GROUP BY ROLLUP",
                    "SELECT region, SUM(total) AS total_sales, COUNT(*) AS order_cnt FROM orders GROUP BY ROLLUP(region)",
                    QUERY_ITERATIONS);

            measure(db, "Q15 GROUP BY CUBE",
                    "SELECT region, SUM(total) AS total_sales FROM orders GROUP BY CUBE(region)",
                    QUERY_ITERATIONS);
        }
    }

    @Test
    void dmlThroughput() throws Exception {
        System.out.println("\n=== DML Throughput: INSERT / UPDATE / DELETE ===");

        // INSERT throughput
        for (int n : new int[]{SMALL, MEDIUM, LARGE}) {
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                createSchema(db);
                JfrSnapshot snap = runWithJfr(() -> insertProducts(db, n));
                double tps = n / Math.max(1, snap.elapsedMs() / 1000.0);
                record("DML", "oltp-pg", n, "INSERT tps", snap.elapsedMs(), snap);
                System.out.printf("  INSERT  rows=%-6d time=%-6dms tps=%-8.0f heap_delta=%-8s gc=%d%n",
                        n, snap.elapsedMs(), tps, snap.heapDeltaMb() + "MB", snap.gcCount());
            }
        }

        // UPDATE throughput (update all rows)
        for (int n : new int[]{SMALL, MEDIUM}) {
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                createSchema(db);
                insertProducts(db, n);
                JfrSnapshot snap = runWithJfr(() ->
                        exec(db, "UPDATE products SET stock = stock + 1 WHERE category = 'Electronics'"));
                record("DML", "oltp-pg", n, "UPDATE", snap.elapsedMs(), snap);
                System.out.printf("  UPDATE  rows=%-6d time=%-6dms heap_delta=%-8s%n",
                        n, snap.elapsedMs(), snap.heapDeltaMb() + "MB");
            }
        }

        // DELETE throughput
        for (int n : new int[]{SMALL, MEDIUM}) {
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                createSchema(db);
                insertProducts(db, n);
                JfrSnapshot snap = runWithJfr(() ->
                        exec(db, "DELETE FROM products WHERE stock < 50"));
                record("DML", "oltp-pg", n, "DELETE", snap.elapsedMs(), snap);
                System.out.printf("  DELETE  rows=%-6d time=%-6dms heap_delta=%-8s%n",
                        n, snap.elapsedMs(), snap.heapDeltaMb() + "MB");
            }
        }
    }

    // ---- helper ----

    private void measure(AutoCloseable db, String label, String sql, int iters) throws Exception {
        // warm-up
        rowCount(db, sql);

        JfrSnapshot snap = runWithJfr(() -> {
            for (int i = 0; i < iters; i++) rowCount(db, sql);
        });
        long perQuery = snap.elapsedMs() / iters;
        record("Complexity", "oltp-pg", FIXED_ROWS, label, perQuery, snap);
        System.out.printf("  %-45s %4dms/query  peak_heap=%-8s gc=%d%n",
                label, perQuery, snap.peakHeapMb() + "MB", snap.gcCount());
    }
}
