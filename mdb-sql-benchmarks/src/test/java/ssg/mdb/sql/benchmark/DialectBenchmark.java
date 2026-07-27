package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.sql.dialects.DialectDatabase;

/**
 * Compares PostgreSQL, MySQL, and Oracle dialects on the same workloads.
 * Focuses on dialect-specific features: upsert, NVL, ON CONFLICT, etc.
 */
class DialectBenchmark extends BenchmarkBase {

    @BeforeEach
    void init() throws Exception { setup(); }

    @Test
    void dialectComparison() throws Exception {
        System.out.println("\n=== Dialect Comparison: PostgreSQL vs MySQL vs Oracle ===");

        int rows = MEDIUM;

        // PostgreSQL
        {
            setup();
            try (MdbDialectDatabase db = oltpPg()) {
                createSchema(db);

                JfrSnapshot ins = runWithJfr(() -> insertProducts(db, rows));
                record("Dialect", "postgresql", rows, "INSERT", ins.elapsedMs(), ins);
                printResult("PostgreSQL INSERT " + rows + " rows", rows, ins.elapsedMs(), ins);

                JfrSnapshot sel = runWithJfr(() ->
                        rowCount(db, "SELECT category, COUNT(*) AS cnt FROM products GROUP BY category"));
                record("Dialect", "postgresql", rows, "GROUP BY", sel.elapsedMs(), sel);
                printResult("PostgreSQL GROUP BY", rows, sel.elapsedMs(), sel);

                // ON CONFLICT upsert (PostgreSQL-specific)
                exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES (1, 'Updated-1', 'Electronics', 99.99, 10)" +
                        " ON CONFLICT (id) DO UPDATE SET name = 'Updated-1', price = 99.99");
                JfrSnapshot upsert = runWithJfr(() -> {
                    for (int i = 1; i <= 100; i++) {
                        exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES ("
                                + i + ", 'Up-" + i + "', 'Electronics', " + (i * 1.5) + ", 5)"
                                + " ON CONFLICT (id) DO UPDATE SET price = " + (i * 1.5));
                    }
                });
                record("Dialect", "postgresql", 100, "ON CONFLICT", upsert.elapsedMs(), upsert);
                printResult("PostgreSQL ON CONFLICT (100 upserts)", 100, upsert.elapsedMs(), upsert);

                // ILIKE
                JfrSnapshot ilike = runWithJfr(() ->
                        rowCount(db, "SELECT * FROM products WHERE name ILIKE 'product-%'"));
                record("Dialect", "postgresql", rows, "ILIKE", ilike.elapsedMs(), ilike);
                printResult("PostgreSQL ILIKE", rows, ilike.elapsedMs(), ilike);
            }
        }

        // MySQL
        {
            setup();
            try (MdbDialectDatabase db = oltpMysql()) {
                createSchema(db);

                JfrSnapshot ins = runWithJfr(() -> insertProducts(db, rows));
                record("Dialect", "mysql", rows, "INSERT", ins.elapsedMs(), ins);
                printResult("MySQL    INSERT " + rows + " rows", rows, ins.elapsedMs(), ins);

                JfrSnapshot sel = runWithJfr(() ->
                        rowCount(db, "SELECT category, COUNT(*) AS cnt FROM products GROUP BY category"));
                record("Dialect", "mysql", rows, "GROUP BY", sel.elapsedMs(), sel);
                printResult("MySQL    GROUP BY", rows, sel.elapsedMs(), sel);

                // ON DUPLICATE KEY UPDATE (MySQL-specific)
                JfrSnapshot upsert = runWithJfr(() -> {
                    for (int i = 1; i <= 100; i++) {
                        exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES ("
                                + i + ", 'Up-" + i + "', 'Electronics', " + (i * 1.5) + ", 5)"
                                + " ON DUPLICATE KEY UPDATE price = VALUES(price)");
                    }
                });
                record("Dialect", "mysql", 100, "ON DUPLICATE KEY", upsert.elapsedMs(), upsert);
                printResult("MySQL    ON DUPLICATE KEY (100 upserts)", 100, upsert.elapsedMs(), upsert);
            }
        }

        // Oracle
        {
            setup();
            try (MdbDialectDatabase db = oltpOracle()) {
                createSchema(db);

                JfrSnapshot ins = runWithJfr(() -> insertProducts(db, rows));
                record("Dialect", "oracle", rows, "INSERT", ins.elapsedMs(), ins);
                printResult("Oracle   INSERT " + rows + " rows", rows, ins.elapsedMs(), ins);

                JfrSnapshot sel = runWithJfr(() ->
                        rowCount(db, "SELECT category, COUNT(*) AS cnt FROM products GROUP BY category"));
                record("Dialect", "oracle", rows, "GROUP BY", sel.elapsedMs(), sel);
                printResult("Oracle   GROUP BY", rows, sel.elapsedMs(), sel);

                // Insert some NULLs
                exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES (99001, NULL, 'TestNull', 0.0, 0)");
                exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES (99002, NULL, 'TestNull', 0.0, 0)");

                // NVL function (Oracle-specific)
                JfrSnapshot nvl = runWithJfr(() ->
                        rowCount(db, "SELECT NVL(name, 'Unknown') AS display_name FROM products WHERE category = 'TestNull'"));
                record("Dialect", "oracle", 2, "NVL", nvl.elapsedMs(), nvl);
                printResult("Oracle   NVL (null substitution)", 2, nvl.elapsedMs(), nvl);
            }
        }
    }

    @Test
    void dialectInsertThroughput() throws Exception {
        System.out.println("\n=== Dialect INSERT Throughput Comparison ===");

        for (DialectDatabase.DialectType dialect : new DialectDatabase.DialectType[]{
                DialectDatabase.DialectType.POSTGRESQL,
                DialectDatabase.DialectType.MYSQL,
                DialectDatabase.DialectType.ORACLE}) {

            for (int rows : new int[]{SMALL, LARGE}) {
                setup();
                try (MdbDialectDatabase db = ssg.mdb.sql.bridge.DialectEngineFactory.oltp(
                        fragmentStore, descriptorStore, null, tempDir, "public", dialect)) {
                    createSchema(db);

                    JfrSnapshot snap = runWithJfr(() -> insertProducts(db, rows));
                    double throughput = rows / Math.max(1, snap.elapsedMs() / 1000.0);
                    record("Throughput", dialect.name(), rows, "INSERT tps", snap.elapsedMs(), snap);
                    System.out.printf("  %-12s rows=%-6d time=%-6dms tps=%-8.0f heap_delta=%-8s%n",
                            dialect.name(), rows, snap.elapsedMs(), throughput, snap.heapDeltaMb() + "MB");
                }
            }
        }
    }
}
