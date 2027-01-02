# mdb-sql-interop-tests — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 5 — interop module (2026-12-31)

### Changes
- Module created (unify_0_2_0 Phase 5, decision D-2): opt-in interop cells
  for the PEX ↔ MDB ↔ MDB-SQL pipeline, in-process, no external services.
- Cells moved from `mdb-sql-bridge`'s `InteroperabilityTest` (the 8 test
  methods / 14 executions): `BridgeRoundTripInteropTest` (full pipeline
  UPDATE/DELETE, JOIN, filtered COUNT), `MultiDialectInteropTest`
  (per-dialect DDL/DML + aggregates × 4 dialects), `OlapInteropTest`
  (window functions, CTEs, mixed engine variant). Decision (in-build smoke
  cell): `fullPipeline_createTableInsertSelect` stays in
  `mdb-sql-bridge` as the one in-build smoke test — the normal build always
  checks the contract; the full cell set is opt-in.
- Cell expansion: `MultiDialectInteropTest.multiDialect_joinRoundTrip`
  (JOIN × 4 dialects — joins were previously exercised only on
  POSTGRESQL).
- Opt-in gating in the module's own build files (Gradle:
  `compileTestJava`/`Test` on `-PskipInteropTests=false`; Maven: surefire
  `skipInteropTests=true` default + install/deploy skip); `nonPublishedProjects`
  entry; dual-reactor include (settings.gradle.kts + root pom).
- Group `interop-sql` (JUnit `@Tag`) + `doc/ci-groups.md` +
  `doc/COMPATIBILITY.md` (matrix + doc sync rule).
