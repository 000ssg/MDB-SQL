# mdb-sql-benchmarks — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

JFR-based performance benchmarks (surefire `*Benchmark` tests) — no JMH.
Measures throughput, heap, GC, and CPU across engine variants and query
complexities.

## Module Invariants

- **`*Benchmark` naming is load-bearing** — the module pom overrides surefire
  `<includes>` to `**/*Benchmark.java`; rename a class and it silently stops
  running.
- **JFR harness is shared** — extend `BenchmarkBase`; capture a `JfrSnapshot`
  via `runWithJfr(label, body)`. Do not inline JVM MXBean sampling.
- **Benchmarks are excluded from the normal CI test run** — they are
  performance measurements, not correctness tests. Results land in
  `doc/BENCHMARK_RESULTS.md`.
- **Not published** — the module is in `skipPublishProjects` (Gradle) and
  excluded from the Maven publish lifecycle.
