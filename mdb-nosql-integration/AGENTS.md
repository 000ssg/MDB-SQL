# mdb-nosql-integration — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

End-to-end integration tests for `mdb-nosql-bridge`. No production code.

## Module Invariants

- **All tests use `InMemoryFragmentStore`** — volatile MDB storage, no
  filesystem setup; fresh store + factory per test (full isolation).
- **Cross-dialect compliance** — `NoSqlDialectComplianceTest` owns the
  MongoDB/Cassandra feature matrix; its home document is
  `doc/NOSQL_COMPLIANCE.md` (root).
- **Given/When/Then structure** within test methods; AssertJ for assertions.
