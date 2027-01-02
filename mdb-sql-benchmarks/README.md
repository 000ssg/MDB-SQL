# mdb-sql-benchmarks

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 17](https://img.shields.io/badge/tests-17-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

JFR-based performance benchmarks for MDB-SQL: engine-variant comparison,
dialect comparison, a query-complexity ladder, temp tables, batch inserts, and
partial-fragment workloads. No JMH — the JDK's built-in Java Flight Recorder
is the measurement harness.

> See [doc/ARCHITECTURE.md](doc/ARCHITECTURE.md) for the benchmark class map
> and the JFR harness. Results and analysis: [doc/BENCHMARK_RESULTS.md](../doc/BENCHMARK_RESULTS.md).

## Running

```bash
# Gradle (from project root)
./gradlew :mdb-sql-benchmarks:test

# Maven
mvn test -pl mdb-sql-benchmarks
```

Benchmark classes use the `*Benchmark` naming pattern (surefire `<includes>`
override); they are excluded from the normal CI test run — they are
performance measurements, not correctness tests.
