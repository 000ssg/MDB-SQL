# mdb-sql-integration — Requirements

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
- Concrete `pex-sql-dialect-{postgresql,mysql,oracle,mssql}` artifacts
  added alongside the shared `pex-sql-dialects` in the Gradle build (the
  Maven pom resolves the dialects transitively via
  `mdb-sql-project-bridge`) — the upgraded PEX no longer registers dialects
  from the shared artifact alone.

## Commit: unify_0_2_0 Phase 4 — testing & coverage policy (2026-12-31)

### Changes
- Coverage policy: test-only module (no production classes) — the gate
  skips it with a log line; this suite exercises the bridge/server code,
  which is measured in those modules' in-module runs. Ledger:
  doc/plans/coverage/WIP_COVERAGE.md.
- Testing (latch audit): the readiness `Thread.sleep(150)` in
  `DistributedSqlTest` was removed — the master's coordination port is
  bound synchronously inside `MdbSqlServer.start()` (`RemoteNodeAcceptor`
  binds before returning), so the sleep was a misleading leftover. The
  remaining `Thread.sleep` sites in this module are 50 ms poll intervals
  inside deadline-bounded loops (the prescribed pattern).

## Commit: unify_0_2_0 Phase 7 — final verification: README sample fixes (2027-01-01)

### Changes
- The README current-state content was pre-rewrite: `InMemoryMdbNamespace`
  (no such class exists) and the `factory.create*Engine()` builder-style API
  (the real API is the static `DialectEngineFactory.oltp` + the per-test
  `dialectDb` / `execute` / `executeUpdate` on `IntegrationTestBase`).
  Fixed: the `IntegrationTestBase` description + sample, the Test
  Infrastructure list (`FileTableDescriptorStore` replaces the stale
  `InMemoryMdbNamespace` entry), and the "Adding New Tests" sample.
