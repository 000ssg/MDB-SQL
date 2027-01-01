# mdb-sql-bridge — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 1 — module doc tier (2026-12-31)

### Changes
- Module doc tier completed: this `doc/REQUIREMENTS.md` established as the
  module's append-only history (Phase 1 added `AGENTS.md` + `CLAUDE.md`
  symlink + `doc/ARCHITECTURE.md` (renamed from `doc/CODE_OVERVIEW.md`) +
  the README badge block — the structural record of Phase 1 is in the root
  `doc/REQUIREMENTS.md` entry).

## Commit: unify_0_2_0 Phase 2 — PEX dialect topology (D-5) (2026-12-31)

### Changes
- Per-dialect PEX artifacts added alongside the shared `pex-sql-dialects`
  (`pex-sql-dialect-{postgresql,mysql,oracle,mssql}`, both reactors) — the
  upgraded PEX no longer registers dialects from the shared artifact alone;
  the bridge factory serves any dialect, so all four are declared.

## Commit: unify_0_2_0 Phase 4 — testing & coverage policy (2026-12-31)

### Changes
- Coverage policy: LINE floor 45 % (baseline 45.11 %, ratcheted to the next
  lower 5 % step) in root `build.gradle.kts` `coverageFloors`, enforced by
  `jacocoCoverageGate` with `-PenableCoverage=true`. Ledger:
  doc/plans/coverage/WIP_COVERAGE.md.

## Commit: unify_0_2_0 Phase 5 — interop module (2026-12-31)

### Changes
- The 8 interop test methods (14 executions) of `InteroperabilityTest`
  moved to the new opt-in `mdb-sql-interop-tests` module
  (`BridgeRoundTripInteropTest` / `MultiDialectInteropTest` /
  `OlapInteropTest`); `fullPipeline_createTableInsertSelect` stays as the
  one in-build smoke cell. Module badge 107 → 93.
- Coverage: the in-module measurement scope shrank with the moved tests
  (45.11 % → 44.3 %) — the LINE floor was re-ratcheted 45 → 40 (next lower
  5 % step; structural re-calibration, recorded in
  doc/plans/coverage/WIP_COVERAGE.md floor history).

## Commit: unify_0_2_0 Phase 7 — final verification: README sample fixes (2027-01-01)

### Changes
- The module README's `DialectEngineFactory` sample was pre-rewrite (an
  instantiated factory with `factory.create*Engine()`); replaced with the
  real static API (`oltp` / `olap` / `streaming` / `mixed` over the storage
  primitives).

## Commit: coverage climb #2 — in-module distributed / predicate / DDL-bridge tests (2027-01-01)

### Changes
- Coverage: the module measured 44.3 % because nine classes had zero
  in-module coverage (the distributed set, `MdbDdlBridge`,
  `MdbPredicateTranslator`) — the distributed path was only exercised
  externally by `mdb-sql-integration`'s `DistributedSqlTest`. Per climb
  target #2 in `doc/plans/coverage/WIP_COVERAGE.md`, 36 in-module tests were
  added:
  - `DistributedSqlNodeTest` (7) — a 1-master + 1-remote cluster via
    `DialectEngineFactory.distributed` on ephemeral ports (port pair for the
    coordination port): role/component wiring per role, master DDL/DML/SELECT
    round-trip, remote→master delta propagation (INSERT, multiple inserts,
    master-side UPDATE), remote VACUUM rejection, close. Propagation reads
    use a FRESH master engine per poll: `MdbBackedSchema` caches the
    `TrackingTable` per engine instance, so an engine created before the
    remote insert would keep reading its stale table (this mirrors the wire
    flow, where every client connection gets its own session engine).
  - `MdbPredicateTranslatorTest` (17) — the push-down translation contract
    (comparison ops, reversed operand order, AND branch selection, BETWEEN,
    non-pushable forms). The translator still has no production callers
    (root ARCHITECTURE limitation #1); these tests pin it for the later
    wiring.
  - `MdbDdlBridgeTest` (12) — schema-change relay (`onTableCreated/Dropped`,
    `onColumnAdded/Dropped`, incl. the `MdbBackedSchema` lazy-load variant)
    and after-DDL reconciliation (`interceptDdlResult`). The bridge is
    likewise unreferenced; pinned standalone.
- Production fix found while writing the tests: `MdbPredicateTranslator`
  resolved the operator only AFTER encoding the literal, so a
  non-pushable operator with an unencodable literal (e.g. `LIKE 'a%'` on a
  numeric column) threw `NumberFormatException` instead of returning
  `Optional.empty()` — the operator is now resolved first, and the
  `unsupportedOperator` test pins it.
- Test count 93 → 129 (module README badge + root Testing table).
- Coverage: 44.3 % → 70.1 % LINE; floor 40 % → 70 % (next-lower 5 % step).
  The floor carries thin headroom (0.1 pt); a variance flake would be fixed
  with pin tests, never by lowering the floor.
