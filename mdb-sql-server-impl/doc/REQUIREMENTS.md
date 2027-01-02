# mdb-sql-server-impl — Requirements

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
- Coverage policy: LINE floor 5 % (baseline 6.27 %) in root
  `build.gradle.kts` `coverageFloors`. The wire/session paths are exercised
  by `mdb-sql-integration` (out-of-module), so the in-module measurement
  reads low; in-module wire tests are the module's biggest climb lever per
  the ledger. Ledger: doc/plans/coverage/WIP_COVERAGE.md.

## Commit: coverage climb #1 — in-module wire tests + session fixes (2027-01-01)

### Changes
- Coverage: the module measured 6.3 % because only `PgTypeMapperTest` ran
  in-module; the wire/session state machine was covered externally by
  `mdb-sql-integration`. Per climb target #1 in
  `doc/plans/coverage/WIP_COVERAGE.md`, 21 in-module tests were added:
  - `PgWireSessionTest` (13) — the PG wire v3 state machine over a scripted
    `DataChannel` (no socket, generic stream-adapter path): startup
    handshake (AuthOk + 7 ParameterStatus + BackendKeyData +
    ReadyForQuery), SSLRequest denied, unsupported protocol version,
    simple-query DDL/DML/SELECT cycles, failure-then-continue, transactions
    (ReadyForQuery I/T status), extended query (Parse/Bind/Describe/
    Execute/Sync), batch INSERT flush at Sync, execute-without-parse error,
    Close, Terminate, malformed frame.
  - `BlockingTransportTest` (6) — lifecycle on ephemeral port 0: port before
    start, bind, double-start, connection dispatch + count, idempotent
    stop, close.
  - `MdbSqlServerTest` (2) — server over a real TCP socket (covers the
    `SocketDataChannel` fast path): standalone start/stop; full client
    handshake + DDL/DML/SELECT exchange.
- Production fixes found while writing the tests:
  - **CommandComplete row count** — `handleSimpleQuery`/`handleExecute`
    built DML tags with a hard-coded 0 (`INSERT 0 0`); the `DmlResult` row
    count of the result now feeds the tag, so clients see `INSERT 0 N`.
  - **Startup / malformed-frame hardening** — on an unsupported protocol
    version `handleStartup` returned without consuming the startup
    parameter payload; the message loop then misread the params as a frame
    (garbage length ≈ 1.9 GiB → `OutOfMemoryError` killed the session
    thread — an `Error`, not caught by `catch (Exception)`). Now: the
    declared startup length is validated (8..8192 bytes; an untrusted
    length is not consumed), the payload is ALWAYS consumed, a failed
    startup replies an error and ends the session (real PG closes the
    connection), and `messageLoop` caps declared frame payloads at 10 MiB —
    a malformed frame replies an error and terminates instead of allocating
    from a client-controlled int. Both behaviours are pinned by tests.
- Test count 33 → 54 (module README badge + root Testing table).
- Coverage: 6.3 % → 73.9 % LINE; floor 5 % → 70 % (next-lower 5 % step —
  the floor is the variance rule, the climb is the plan).

## Commit: Windows port steal — BlockingTransport adopts a pre-bound channel (2027-01-01)

### Problem (CI run 143801856152, windows-latest only)
All seven `DistributedSqlTest` tests failed with `java.net.BindException` on the
remote node's data bind. Mechanism: the integration test probed a port (open,
record, close) and passed it to `MdbSqlServer.start`, which binds it only at the
END of startup — after `DistributedSqlNode.start` has already opened the
remote's `MasterChannel` client socket on port 0. Windows recycles just-freed
ephemeral ports to the next port-0 socket, so the client socket took the port
the probe had just released, and the data bind collided with it — deterministic
7/7. POSIX sequential allocation never reproduces it. Retrying cannot fix it:
the port is not "temporarily busy" — it is held by a socket the same JVM owns.

### Changes
- New adopting constructor `BlockingTransport(ServerSocketChannel
  preBoundChannel)`: `start` uses the provided channel as-is (no open, no
  bind; blocking mode + `SO_REUSEADDR` are the caller's job), `port()` reports
  the channel's bound port, `stop()` closes it as before. The existing
  `(host, port)` constructor is unchanged.
- Makes the invariant expressible: a secured port must stay secured until the
  listener that owns it — on Windows the probe→bind window is a TOCTOU that
  the OS resolves against you.
- `BlockingTransportTest` +1 (`adopt_preBoundChannel_servesConnectionsOnItsPort`):
  `port()` before start, adoption without rebind, the accept loop on the adopted
  channel, `stop` closing the channel. Test count 54 → 55 (module README badge
  + root Testing table).
