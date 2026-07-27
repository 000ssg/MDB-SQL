package ssg.mdb.sql.benchmark;

import org.junit.jupiter.api.*;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.sql.dialects.DialectDatabase;

/**
 * Benchmarks for temporary table performance.
 *
 * <p>Measures:
 * <ul>
 *   <li>{@link #benchmarkTempTableInsert} — insert 1 000 rows into a temp table (no live merge)</li>
 *   <li>{@link #benchmarkTempTableSelect} — select all rows from a temp table with a filter</li>
 *   <li>{@link #benchmarkTempVsPermanentInsert} — compare temp vs permanent insert throughput</li>
 * </ul>
 *
 * <p>Expected outcome: temp table inserts should be at least as fast as permanent inserts
 * because they bypass the live-snapshot merge step.</p>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TempTableBenchmark extends BenchmarkBase {

    private static final int INSERT_ROWS = 1_000;
    private static final int ITERATIONS  = 3;

    private MdbDialectDatabase db;

    @BeforeEach
    void setUp() throws Exception {
        setup();
        db = oltpPg();
    }

    @AfterEach
    void tearDown() throws Exception {
        teardown(db);
    }

    // -----------------------------------------------------------------------
    // Benchmark 1 — temp table insert
    // -----------------------------------------------------------------------

    @Test
    @Order(1)
    void benchmarkTempTableInsert() throws Exception {
        System.out.println("\n=== TempTableBenchmark: INSERT 1000 rows into TEMP table ===");

        long medianMs = timedMs(ITERATIONS, () -> {
            exec(db, "CREATE TEMP TABLE IF NOT EXISTS bench_temp " +
                     "(id INTEGER NOT NULL, val VARCHAR(50))");
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO bench_temp (id, val) VALUES (" + i + ", 'row-" + i + "')");
            }
            db.mdbDatabase().cleanupTempTables();
        });

        JfrSnapshot jfr = runWithJfr(() -> {
            exec(db, "CREATE TEMP TABLE IF NOT EXISTS bench_temp2 " +
                     "(id INTEGER NOT NULL, val VARCHAR(50))");
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO bench_temp2 (id, val) VALUES (" + i + ", 'x')");
            }
            db.mdbDatabase().cleanupTempTables();
        });

        printResult("TEMP TABLE INSERT (1000 rows)", INSERT_ROWS, medianMs, jfr);
        record("temp_insert", "postgresql", INSERT_ROWS, "INSERT", medianMs, jfr);

        Assertions.assertTrue(medianMs < 30_000, "Temp insert should complete in <30s");
    }

    // -----------------------------------------------------------------------
    // Benchmark 2 — temp table select with filter
    // -----------------------------------------------------------------------

    @Test
    @Order(2)
    void benchmarkTempTableSelect() throws Exception {
        System.out.println("\n=== TempTableBenchmark: SELECT from TEMP table with filter ===");

        // Setup: populate temp table once
        exec(db, "CREATE TEMP TABLE sel_temp (id INTEGER NOT NULL, score INTEGER)");
        for (int i = 1; i <= INSERT_ROWS; i++) {
            exec(db, "INSERT INTO sel_temp (id, score) VALUES (" + i + ", " + (i % 100) + ")");
        }

        long medianMs = timedMs(ITERATIONS, () ->
                db.execute("SELECT * FROM sel_temp WHERE score > 50"));

        JfrSnapshot jfr = runWithJfr(() ->
                db.execute("SELECT * FROM sel_temp WHERE score > 50"));

        printResult("TEMP TABLE SELECT (score > 50)", INSERT_ROWS, medianMs, jfr);
        record("temp_select", "postgresql", INSERT_ROWS, "SELECT", medianMs, jfr);

        Assertions.assertTrue(medianMs < 10_000, "Temp select should complete in <10s");
    }

    // -----------------------------------------------------------------------
    // Benchmark 3 — temp vs permanent insert comparison
    // -----------------------------------------------------------------------

    @Test
    @Order(3)
    void benchmarkTempVsPermanentInsert() throws Exception {
        System.out.println("\n=== TempTableBenchmark: TEMP vs PERMANENT insert throughput ===");

        // Permanent table insert
        exec(db, "CREATE TABLE perm_bench (id INTEGER NOT NULL, val VARCHAR(50))");
        long permMs = timedMs(ITERATIONS, () -> {
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO perm_bench (id, val) VALUES (" + i + ", 'row-" + i + "')");
            }
        });

        // Temp table insert (fresh table each iteration due to cleanup)
        long tempMs = timedMs(ITERATIONS, () -> {
            exec(db, "CREATE TEMP TABLE IF NOT EXISTS temp_bench " +
                     "(id INTEGER NOT NULL, val VARCHAR(50))");
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO temp_bench (id, val) VALUES (" + i + ", 'row-" + i + "')");
            }
            db.mdbDatabase().cleanupTempTables();
        });

        JfrSnapshot jfrPerm = runWithJfr(() -> {
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO perm_bench (id, val) VALUES (" + (INSERT_ROWS + i) + ", 'x')");
            }
        });
        JfrSnapshot jfrTemp = runWithJfr(() -> {
            exec(db, "CREATE TEMP TABLE IF NOT EXISTS cmp_temp (id INTEGER NOT NULL, val VARCHAR(50))");
            for (int i = 1; i <= INSERT_ROWS; i++) {
                exec(db, "INSERT INTO cmp_temp (id, val) VALUES (" + i + ", 'x')");
            }
            db.mdbDatabase().cleanupTempTables();
        });

        System.out.printf("  Permanent: %dms  |  Temp: %dms%n", permMs, tempMs);
        printResult("PERM  INSERT (1000 rows)", INSERT_ROWS, permMs, jfrPerm);
        printResult("TEMP  INSERT (1000 rows)", INSERT_ROWS, tempMs, jfrTemp);

        record("perm_insert",  "postgresql", INSERT_ROWS, "INSERT", permMs, jfrPerm);
        record("temp_insert2", "postgresql", INSERT_ROWS, "INSERT", tempMs, jfrTemp);

        Assertions.assertTrue(tempMs < 30_000, "Temp insert should complete in <30s");
        Assertions.assertTrue(permMs < 30_000, "Perm insert should complete in <30s");
    }
}
