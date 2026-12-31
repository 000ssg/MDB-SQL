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
