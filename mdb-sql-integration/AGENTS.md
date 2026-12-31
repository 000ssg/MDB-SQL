# mdb-sql-integration — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

End-to-end integration tests for the SQL side of MDB-SQL. No production code.

## Module Invariants

- **All tests use `InMemoryFragmentStore`** — volatile MDB storage, no disk I/O;
  schema metadata in `@TempDir`.
- **Extend `IntegrationTestBase`** — it sets up `MdbDialectDatabase`
  (POSTGRESQL) per test; use `dialectFor(DialectType)` for other dialects and
  `dialectDb.mdbDatabase()` to reach the OLAP/streaming engines.
- **`MinimalPgClient` for wire assertions** — hand-rolled PG wire v3 client
  (no JDBC dependency in test scope); wire-protocol tests must assert on wire
  semantics, not on JDBC conveniences.
- **Cross-dialect compliance** — `SqlDialectComplianceTest` owns the feature
  matrix; its home document is `doc/COMPLIANCE.md` (root).

## Test Naming

- `test<Operation><Condition>` — e.g. `testCreateTableAndInsertRow`
- `test<Feature>With<Variant>` — e.g. `testSelectWithGroupBy`
