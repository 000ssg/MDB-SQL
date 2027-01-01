# mdb-sql-server-impl — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

PostgreSQL wire protocol v3 TCP server over `mdb-sql-bridge`. Purely a
transport/protocol layer — no SQL parsing or execution here; all SQL is
delegated to the bridge.

## Module Invariants

- **No SQL logic in this module** — bytes in, SQL strings out. `PgWireSession`
  calls `MdbDialectDatabase.execute/executeBatch` and stops there.
- **Transport is decoupled** — `MdbSqlServer` depends only on the
  `NetworkTransport` interface; `ConnectionHandler` receives a `DataChannel`
  and nothing else. The transport layer knows nothing about the PG wire
  protocol; the server knows nothing about sockets.
- **Extended-query batch pipeline** — `Parse` stores the template, `Bind`
  accumulates params, `Execute` is a NOP in batch mode, `Sync` flushes via a
  single `executeBatch` call. Do not break the flush-at-Sync contract.
- **COMMIT/ROLLBACK drop session temp tables** — via
  `sqlDatabase.cleanupTempTables()`; keep this coupled to transaction end.
- **Auth is trust (no password)** — do not add authentication mechanisms
  without updating both `PgWireSession` and `MdbSqlServerConfig`.
- **`PgTypeMapper` is the single OID mapping** — MDB `ColumnType` → PostgreSQL
  OID and value (de)serialization live there, not in the session.
- **Never allocate from a client-controlled length** — the declared startup
  length is validated (8..8192 bytes) before the payload is consumed, the
  startup payload is ALWAYS consumed (even on an unsupported version), and
  `messageLoop` caps frame payloads at 10 MiB — a malformed frame replies an
  error and terminates the session. A failed startup ends the session after
  the error response (real PG closes the connection).
- **An OOM is an `Error`** — `run()` catches `Exception`; a thread that
  throws an `Error` dies silently. The length guards above exist because a
  misread/garbage length used to OOM the session thread.

## Test Patterns

In-module: `PgTypeMapperTest` (OID mapping), `PgWireSessionTest` (the wire
v3 state machine over a scripted `DataChannel` — no socket),
`BlockingTransportTest` (transport lifecycle, port 0), `MdbSqlServerTest`
(server over a real TCP socket — the `SocketDataChannel` fast path).
End-to-end wire coverage also lives in `mdb-sql-integration`
(`NetworkTransportTest`, `PgWireProtocolTest`, using the `MinimalPgClient`
hand-rolled PG client). Tests bind port 0 (ephemeral).
