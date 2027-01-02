# mdb-sql-benchmarks — Architecture

> Part of the [MDB-SQL project](../../doc/ARCHITECTURE.md).

## Purpose

JFR-based performance benchmarks run as surefire `*Benchmark` tests. Each benchmark captures CPU samples, GC heap summaries, elapsed time, and disk footprint using Java Flight Recorder (JDK built-in) without JMH.

## Benchmark Classes

| Class | What is measured |
|-------|-----------------|
| `BenchmarkBase` | JFR harness: `runWithJfr()` capturing `JfrSnapshot`; engine factories; DDL/DML helpers |
| `EngineVariantBenchmark` | OLTP-PG vs OLAP vs Streaming: INSERT/SELECT/GROUP BY at SMALL(500), MEDIUM(2000), LARGE(8000) rows |
| `DialectBenchmark` | PostgreSQL vs MySQL vs Oracle: INSERT throughput + dialect features (RETURNING, ON DUPLICATE KEY, NVL) |
| `QueryComplexityBenchmark` | Q1–Q15 complexity ladder: full scan → filter → aggregate → join → CTE → window → ROLLUP/CUBE; DML throughput |
| `TempTableBenchmark` | Temp table INSERT throughput, SELECT with filter, temp vs permanent comparison |
| `BatchInsertBenchmark` | `execute()` 1-by-1 vs `executeBatch(Stream)` at MEDIUM/LARGE; 5k×5k hash-join + index lookup |
| `PartialFragmentBenchmark` | Partial-fragment encoding paths under sparse-update workloads |

Measurements land in [doc/BENCHMARK_RESULTS.md](../../doc/BENCHMARK_RESULTS.md).

## JFR Harness

`BenchmarkBase.runWithJfr(String label, Runnable body)` returns a `JfrSnapshot` record containing:
- `elapsedMs` — wall clock
- `heapBefore` / `heapAfter` / `heapPeak` — heap in MB from `MemoryMXBean`
- `cpuLoadPct` — CPU load from `OperatingSystemMXBean`
- `cpuSamples` — `jdk.CPUSample` events (20ms period)
- `gcCount` / `gcDurationMs` — GC events
- `diskBytes` — size of temp directory after the run

Surefire configuration adds:
```xml
-XX:+FlightRecorder -Xmx1500m -Xms256m --enable-preview
```

## Surefire Include Pattern

Benchmark classes use naming pattern `*Benchmark` (not `*Test`), so the parent pom's default surefire include pattern would miss them. The `mdb-sql-benchmarks/pom.xml` overrides the surefire `<includes>` to add `**/*Benchmark.java`.

The benchmarks are excluded from the normal CI test run (`-x :mdb-sql-benchmarks:test` / the Maven equivalent) — they are performance measurements, not correctness tests.
