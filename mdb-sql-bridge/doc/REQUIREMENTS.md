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
