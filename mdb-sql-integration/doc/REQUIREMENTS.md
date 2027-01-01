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

## Commit: Windows port steal — DistributedSqlTest holds all three cluster ports until the listeners own them (2027-01-01)

### Problem (CI run 143801856152, windows-latest only)
Every `DistributedSqlTest` test (7/7; 150 tests → 7 failed) died with
`java.net.BindException` on the remote node's data bind. The old flow was
probe-then-bind: `findFreePortPair()` secured P/P+1 and closed its probes,
`findFreePort()` secured R and closed its probe, then the master and remote
were started. Windows recycles just-freed ephemeral ports to the next port-0
socket, so (a) the remote's `MasterChannel` client socket — opened inside
`DistributedSqlNode.start` BEFORE the data bind — could take R back, and (b)
the P/P+1 probes could even hand out R ∈ {P, P+1}. Deterministic 7/7 on
windows-latest; POSIX sequential allocation never reproduces it.

### Changes
- Replaced the two probe helpers with `acquireClusterPorts()`: all three ports
  (master data P, coordination P+1, remote data R) are chosen while all three
  are simultaneously bound — R is assigned while P and P+1 are held, so
  R ∉ {P, P+1}. The P/P+1 probes close as soon as R is secured (safe: the
  master's startup path performs only exact-port binds — no port-0
  allocations — between the probes closing and the master's real binds). The
  remote data socket is returned OPEN.
- The remote transport is built with the `BlockingTransport(ServerSocketChannel)`
  adopting constructor — R stays bound through the remote's startup, so the
  `MasterChannel` client socket cannot take it (server-impl owns that path).
- Full mechanism + cross-repo context: root doc/REQUIREMENTS.md entry of the
  same date.
