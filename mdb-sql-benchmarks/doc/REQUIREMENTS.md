# mdb-sql-benchmarks — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 1 — module doc tier (2026-12-31)

### Changes
- Module doc tier completed: this `doc/REQUIREMENTS.md` established as the
  module's append-only history (Phase 1 added `AGENTS.md` + `CLAUDE.md`
  symlink + `doc/ARCHITECTURE.md` (renamed from `doc/CODE_OVERVIEW.md`) +
  NEW `README.md` (the module had none) + the README badge block — the
  structural record of Phase 1 is in the root `doc/REQUIREMENTS.md` entry).

## Commit: unify_0_2_0 Phase 2 — PEX dialect topology (D-5) (2026-12-31)

### Changes
- Concrete `pex-sql-dialect-{postgresql,mysql,oracle,mssql}` artifacts
  added alongside the shared `pex-sql-dialects` in the Gradle build (the
  Maven pom resolves the dialects transitively via
  `mdb-sql-project-bridge`) — the upgraded PEX no longer registers dialects
  from the shared artifact alone.

## Commit: unify_0_2_0 Phase 4 — testing & coverage policy (2026-12-31)

### Changes
- Coverage policy: out of scope for the coverage floor (JFR performance
  measurements, not correctness tests); the gate excludes the module from
  instrumentation and the floor computation. Ledger:
  doc/plans/coverage/WIP_COVERAGE.md.
- Testing (latch audit): the two `Thread.sleep(50)` sites in
  `BenchmarkBase` are heap-sampling pauses (after `System.gc()`, before/after
  the heap measurement), not async-wait mechanisms — compliant as-is.
