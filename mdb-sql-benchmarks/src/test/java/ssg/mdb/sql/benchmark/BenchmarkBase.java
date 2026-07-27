package ssg.mdb.sql.benchmark;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.mdb.sql.bridge.OlapMdbDatabase;
import ssg.mdb.sql.bridge.StreamingMdbDatabase;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Base class for MDB-SQL benchmarks. Provides JFR recording,
 * heap/CPU sampling, and structured result printing.
 */
public abstract class BenchmarkBase {

    @TempDir
    protected Path tempDir;

    protected FragmentStore fragmentStore;
    protected TableDescriptorStore descriptorStore;
    private int setupCount = 0;

    protected static final int SMALL  = 500;
    protected static final int MEDIUM = 2_000;
    protected static final int LARGE  = 8_000;

    protected static final List<BenchmarkResult> ALL_RESULTS = new ArrayList<>();

    protected void setup() throws Exception {
        // Each call gets a unique subdirectory so FileTableDescriptorStore files
        // from a previous iteration don't bleed into the next iteration.
        Path iterDir = tempDir.resolve("setup-" + setupCount++);
        java.nio.file.Files.createDirectories(iterDir);
        fragmentStore  = new InMemoryFragmentStore();
        descriptorStore = new FileTableDescriptorStore(iterDir);
    }

    protected void teardown(AutoCloseable db) throws Exception {
        if (db != null) db.close();
    }

    // ---- Engine helpers ----

    protected MdbDialectDatabase oltpPg() throws Exception {
        return DialectEngineFactory.oltp(fragmentStore, descriptorStore, null,
                tempDir, "public", DialectDatabase.DialectType.POSTGRESQL);
    }

    protected MdbDialectDatabase oltpMysql() throws Exception {
        return DialectEngineFactory.oltp(fragmentStore, descriptorStore, null,
                tempDir, "public", DialectDatabase.DialectType.MYSQL);
    }

    protected MdbDialectDatabase oltpOracle() throws Exception {
        return DialectEngineFactory.oltp(fragmentStore, descriptorStore, null,
                tempDir, "public", DialectDatabase.DialectType.ORACLE);
    }

    protected OlapMdbDatabase olapEngine() throws Exception {
        return DialectEngineFactory.olap(fragmentStore, descriptorStore, null, tempDir, "public");
    }

    // ---- DDL / DML helpers ----

    protected void exec(AutoCloseable db, String sql) {
        var result = switch (db) {
            case MdbDialectDatabase d  -> d.execute(sql);
            case OlapMdbDatabase d     -> d.execute(sql);
            case StreamingMdbDatabase d -> d.execute(sql);
            default -> throw new IllegalArgumentException("Unknown DB type: " + db.getClass());
        };
        if (result.isFailure()) {
            throw new RuntimeException("SQL failed [" + sql.substring(0, Math.min(80, sql.length())) + "]: " + result.error());
        }
    }

    protected long rowCount(AutoCloseable db, String sql) {
        var result = switch (db) {
            case MdbDialectDatabase d  -> d.execute(sql);
            case OlapMdbDatabase d     -> d.execute(sql);
            case StreamingMdbDatabase d -> d.execute(sql);
            default -> throw new IllegalArgumentException("Unknown DB type: " + db.getClass());
        };
        if (result.isSuccess() && result.value() instanceof QueryResult qr) {
            return qr.rowCount();
        }
        return -1;
    }

    // ---- Schema setup ----

    protected void createSchema(AutoCloseable db) {
        exec(db, """
            CREATE TABLE products (
                id       INTEGER NOT NULL,
                name     VARCHAR(100),
                category VARCHAR(50),
                price    DOUBLE,
                stock    INTEGER
            )
            """);
        exec(db, """
            CREATE TABLE orders (
                id         INTEGER NOT NULL,
                product_id INTEGER NOT NULL,
                qty        INTEGER,
                total      DOUBLE,
                region     VARCHAR(30)
            )
            """);
    }

    protected void insertProducts(AutoCloseable db, int count) {
        String[] categories = {"Electronics", "Clothing", "Books", "Food", "Sports"};
        for (int i = 1; i <= count; i++) {
            String cat = categories[i % categories.length];
            double price = 10.0 + (i % 990);
            int stock = i % 200;
            exec(db, "INSERT INTO products (id, name, category, price, stock) VALUES ("
                    + i + ", 'Product-" + i + "', '" + cat + "', " + price + ", " + stock + ")");
        }
    }

    protected void insertOrders(AutoCloseable db, int count) {
        String[] regions = {"North", "South", "East", "West", "Central"};
        for (int i = 1; i <= count; i++) {
            int productId = (i % (count / 2 == 0 ? count / 2 : 1)) + 1;
            int qty = (i % 10) + 1;
            double total = qty * (10.0 + (i % 90));
            String region = regions[i % regions.length];
            exec(db, "INSERT INTO orders (id, product_id, qty, total, region) VALUES ("
                    + i + ", " + productId + ", " + qty + ", " + total + ", '" + region + "')");
        }
    }

    // ---- Timing ----

    /** Run a timed block N times, return median milliseconds. */
    protected long timedMs(int iterations, Runnable block) {
        long[] times = new long[iterations];
        for (int i = 0; i < iterations; i++) {
            long t0 = System.nanoTime();
            block.run();
            times[i] = System.nanoTime() - t0;
        }
        java.util.Arrays.sort(times);
        return times[iterations / 2] / 1_000_000;
    }

    // ---- JFR recording ----

    protected JfrSnapshot runWithJfr(Runnable workload) throws Exception {
        Runtime rt = Runtime.getRuntime();
        MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
        com.sun.management.OperatingSystemMXBean osBean =
                (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

        System.gc();
        Thread.sleep(50);
        long heapBefore = memBean.getHeapMemoryUsage().getUsed();

        Path jfrFile = tempDir.resolve("bench-" + System.nanoTime() + ".jfr");
        try (var recording = new Recording()) {
            recording.enable("jdk.CPUSample").withPeriod(Duration.ofMillis(20));
            recording.enable("jdk.GCHeapSummary");
            recording.enable("jdk.GarbageCollection");
            recording.enable("jdk.ObjectAllocationInNewTLAB");
            recording.setMaxSize(32 * 1024 * 1024);
            recording.start();

            long t0 = System.nanoTime();
            workload.run();
            long elapsed = System.nanoTime() - t0;

            // Sample CPU at end
            double cpuLoad = osBean.getProcessCpuLoad() * 100.0;

            recording.stop();
            recording.dump(jfrFile);

            System.gc();
            Thread.sleep(50);
            long heapAfter = memBean.getHeapMemoryUsage().getUsed();

            // Parse JFR
            long cpuSamples = 0;
            long gcCount = 0;
            long gcDurationMs = 0;
            long peakHeap = 0;

            try (var rf = new RecordingFile(jfrFile)) {
                while (rf.hasMoreEvents()) {
                    RecordedEvent event = rf.readEvent();
                    String name = event.getEventType().getName();
                    switch (name) {
                        case "jdk.CPUSample" -> cpuSamples++;
                        case "jdk.GarbageCollection" -> {
                            gcCount++;
                            gcDurationMs += event.getDuration().toMillis();
                        }
                        case "jdk.GCHeapSummary" -> {
                            try {
                                long used = event.getLong("heapUsed");
                                if (used > peakHeap) peakHeap = used;
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }

            long diskBytes = 0;
            try (var walk = Files.walk(tempDir)) {
                diskBytes = walk.filter(Files::isRegularFile)
                        .filter(p -> !p.toString().endsWith(".jfr"))
                        .mapToLong(p -> {
                            try { return Files.size(p); } catch (Exception e) { return 0; }
                        }).sum();
            }

            return new JfrSnapshot(
                    elapsed / 1_000_000,
                    heapBefore, heapAfter,
                    peakHeap > 0 ? peakHeap : heapAfter,
                    cpuLoad,
                    cpuSamples,
                    gcCount, gcDurationMs,
                    diskBytes
            );
        } finally {
            Files.deleteIfExists(jfrFile);
        }
    }

    // ---- Result model ----

    public record JfrSnapshot(
            long elapsedMs,
            long heapBeforeBytes,
            long heapAfterBytes,
            long peakHeapBytes,
            double cpuLoadPct,
            long cpuSamples,
            long gcCount,
            long gcDurationMs,
            long diskBytes
    ) {
        public String heapDeltaMb() {
            return String.format("%.1f", (heapAfterBytes - heapBeforeBytes) / 1024.0 / 1024.0);
        }
        public String peakHeapMb() {
            return String.format("%.1f", peakHeapBytes / 1024.0 / 1024.0);
        }
        public String diskKb() {
            return String.format("%.1f", diskBytes / 1024.0);
        }
    }

    public record BenchmarkResult(
            String scenario,
            String engine,
            int rows,
            String operation,
            long medianMs,
            JfrSnapshot jfr
    ) {}

    protected void record(String scenario, String engine, int rows, String op,
                          long medianMs, JfrSnapshot jfr) {
        ALL_RESULTS.add(new BenchmarkResult(scenario, engine, rows, op, medianMs, jfr));
    }

    protected void printResult(String label, int rows, long medianMs, JfrSnapshot jfr) {
        System.out.printf("  %-50s rows=%-6d time=%-6dms heap_delta=%-8s peak_heap=%-8s cpu=%.1f%% gc=%d disk=%-8s%n",
                label, rows, medianMs,
                jfr.heapDeltaMb() + "MB",
                jfr.peakHeapMb() + "MB",
                jfr.cpuLoadPct(),
                jfr.gcCount(),
                jfr.diskKb() + "KB");
    }
}
