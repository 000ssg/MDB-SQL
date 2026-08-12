# mdb-sql-server — Code Overview

> Part of the [MDB-SQL project](../../doc/CODE_OVERVIEW.md).

---

## Purpose

`mdb-sql-server` exposes MDB-SQL over the **PostgreSQL wire protocol v3** on a TCP port. It is purely a transport/protocol layer — no SQL parsing or execution happens here. All SQL is delegated to `mdb-sql-bridge`.

---

## Component Map

```
mdb-sql-server/
└── src/main/java/ssg/mdb/sql/server/
    ├── NetworkTransport.java         ← interface: start(ConnectionHandler), stop(), port(), isRunning()
    ├── ConnectionHandler.java        ← @FunctionalInterface: handle(DataChannel)
    ├── BlockingTransport.java        ← default: ServerSocketChannel + virtual threads
    ├── LegoFlowTransport.java        ← lego-flow ServiceContext integration
    ├── SocketDataChannel.java        ← DataChannel adapter over blocking SocketChannel
    ├── MdbSqlServer.java             ← lifecycle manager: wires transport + session factory
    ├── PgWireSession.java            ← per-connection PG wire v3 state machine
    ├── MdbSqlServerConfig.java       ← immutable config with builder
    └── PgTypeMapper.java             ← ColumnType → PostgreSQL OID; value formatting
```

---

## Architecture

```
TCP port
  ↓
NetworkTransport (BlockingTransport or LegoFlowTransport)
  → accept loop: one virtual thread per connection
    ↓
ConnectionHandler.handle(DataChannel)
  ↓
PgWireSession (per connection)
  ├── startup handshake (AuthenticationOk + ReadyForQuery)
  ├── simple query ('Q' message)
  │     → MdbDialectDatabase.execute(sql)
  │     → CommandComplete + DataRow* + ReadyForQuery
  └── extended query
        → Parse ('P') → stores template
        → Bind ('B')  → accumulates params in batchParams
        → Execute ('E') → noop (batch mode)
        → Sync ('S')  → flushes batchParams via executeBatch
```

---

## Key Classes

### NetworkTransport

Minimal interface decoupling TCP accept logic from session creation. `MdbSqlServer.start(config)` creates a `BlockingTransport`; `MdbSqlServer.start(config, transport)` accepts custom transports.

### BlockingTransport

Uses `ServerSocketChannel.configureBlocking(true)` with port 0 for ephemeral binding in tests. Accept loop runs on a dedicated virtual thread; each accepted channel spawns another virtual thread for the connection handler.

### LegoFlowTransport

Follows the lego-flow `PassThroughConnection` pattern. Holds a `ServiceContext` (defaults to `DefaultServiceContext(ServiceUser.anonymous())`). Records connection events in `ProcessorStatistics` and updates `ApplicationScope` attributes for monitoring.

### PgWireSession

State machine for one TCP connection. Reads PG wire v3 messages in a loop until the client disconnects.

Extended-query batch pipeline:
1. `Parse ('P')` — stores the SQL template.
2. `Bind ('B')` — calls `parseBindParams()` and appends to `batchParams`.
3. `Execute ('E')` — NOP in batch mode.
4. `Sync ('S')` — calls `sqlDatabase.executeBatch(template, batchParams.stream())` then resets batch state.

COMMIT / ROLLBACK: calls `sqlDatabase.cleanupTempTables()` to drop session-scoped temp tables.

### PgTypeMapper

Maps MDB `ColumnType` to PostgreSQL OIDs (INT4=23, INT8=20, TEXT=25, VARCHAR=1043, DATE=1082, TIMESTAMP=1114, FLOAT8=701, NUMERIC=1700, BOOL=16, BYTEA=17).

`formatValue(Object, int oid)` converts Java objects to their PostgreSQL text representation.
`parseValue(String, int oid)` parses extended-query parameters from text format.

---

## Unit Tests

| Test Class | Tests | Coverage |
|-----------|-------|---------|
| `PgTypeMapperTest` | 33 | All OID mappings, formatValue (bool/date/timestamp/decimal), parseValue roundtrips, OID constants |
| **Total** | **33** | |

---

## Known Issues and Proposals

See [root CODE_OVERVIEW.md](../../doc/CODE_OVERVIEW.md#inconsistencies-inefficiencies-and-ambiguities-found) for the full list. Server-specific issues:

1. **`batchParams` accumulates in memory** — no streaming backpressure between Bind and Sync.
2. **`txManager` null in standard config** — `BEGIN` silently fails when no `TransactionManager` is provided; `PgWireSession` catches and logs the NPE.
3. **No TLS** — wire protocol is plaintext; unsuitable for production without a TLS terminator.
4. **No prepared statement cache** — SQL is re-parsed on each simple query; `PgWireSession` only caches the template for extended-query mode.
