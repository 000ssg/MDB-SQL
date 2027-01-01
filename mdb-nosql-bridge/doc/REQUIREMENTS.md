# mdb-nosql-bridge — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 1 — module doc tier (2026-12-31)

### Changes
- Module doc tier added (AGENTS.md + CLAUDE.md symlink + doc/REQUIREMENTS.md
  + doc/ARCHITECTURE.md) as part of the unify_0_2_0 discipline cloning
  (doc/plans/unify_0_2_0-PLAN.md). Prior to this the module had no doc/ tier.

## Commit: unify_0_2_0 Phase 2 — PEX dialect topology (D-5) (2026-12-31)

### Changes
- Concrete `pex-nosql-dialect-{mongodb,cassandra}` artifacts added alongside
  the shared `pex-nosql-dialects` (both reactors — pom and Gradle build) —
  the upgraded PEX no longer registers dialects from the shared artifact
  alone.

## Commit: unify_0_2_0 Phase 4 — testing & coverage policy (2026-12-31)

### Changes
- Coverage policy: no in-module tests (the suite lives in
  `mdb-nosql-integration`) — the gate skips the module with a log line.
  Making this module measurable in-module is climb target 3 in the ledger.
  Ledger: doc/plans/coverage/WIP_COVERAGE.md.

## Commit: coverage climb #3 — in-module test suite + floor 90 (2027-01-01)

### Changes
- 36 in-module tests added — `SimpleJsonTest` (11; scalars, NaN/Infinity →
  null, string escaping, collections, unknown-object fallback, malformed
  input), `MdbCollectionSerializerTest` (6; mixed-type round-trips, the
  exact byte-layout walk, `_id` excluded from the JSON slot, null/short
  input), `TrackingNoSqlCollectionTest` (14; modified-`_id` tracking on
  every write path, pre-scan failure non-critical, lifecycle, passthrough,
  the 25 % partial-fragment threshold), `NoSqlDialectFactoryTest` (5;
  Mongo + Cassandra engine creation, the persist → load cycle over a
  shared `InMemoryFragmentStore` — the Cassandra wrapper is a session
  facade reached through `underlying()`).
- Coverage policy flip: the module now carries a floor (0.90 in root
  `build.gradle.kts`) — the gate's "no in-module tests" skip no longer
  applies. Measured 92.1 % LINE. Ledger: doc/plans/coverage/WIP_COVERAGE.md
  (climb #3, floor history).
- Test-scope dependency `ssg:mdb-server-java` added (both reactors) —
  `InMemoryFragmentStore` lives in MDB's server module.
- Doc fix: `MdbCollectionSerializer` javadoc said little-endian; the code
  uses the `ByteBuffer` default (big-endian) — corrected, and the
  layout-contract test pins the actual order.
