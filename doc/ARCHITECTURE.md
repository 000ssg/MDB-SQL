# MDB-SQL — Architecture

> Per-module architecture:
> - [mdb-sql-bridge/doc/ARCHITECTURE.md](mdb-sql-bridge/doc/ARCHITECTURE.md)
> - [mdb-sql-server-impl/doc/ARCHITECTURE.md](mdb-sql-server-impl/doc/ARCHITECTURE.md)
> - [mdb-sql-integration/doc/ARCHITECTURE.md](mdb-sql-integration/doc/ARCHITECTURE.md)
> - [mdb-sql-benchmarks/doc/ARCHITECTURE.md](mdb-sql-benchmarks/doc/ARCHITECTURE.md)
> - [mdb-nosql-bridge/doc/ARCHITECTURE.md](mdb-nosql-bridge/doc/ARCHITECTURE.md)
> - [mdb-nosql-integration/doc/ARCHITECTURE.md](mdb-nosql-integration/doc/ARCHITECTURE.md)

## Project Goals

MDB-SQL gives **MDB** (a columnar Java/C++ database engine) a full SQL interface by wiring it to **PEX-SQL** (an in-memory SQL engine). Clients can use any PostgreSQL-compatible tool — `psql`, JDBC, DBeaver — to issue OLTP, OLAP, and streaming SQL against columnar MDB data.

Primary objectives:
1. Full DML/DDL over MDB via PEX-SQL query execution.
2. PostgreSQL wire protocol v3 so standard clients work without modification.
3. Multi-dialect support (Oracle, MySQL, MSSQL, PostgreSQL) through PEX-SQL's dialect layer.
4. OLAP extensions (window functions, CTEs, ROLLUP/CUBE) via PEX-SQL's OLAP engine.
5. Streaming SQL (tumbling/hopping windows) via PEX-SQL's `StreamSimulator`.
6. Distributed MDB clusters — master/remote topology with delta propagation.
7. Pluggable networking (default `BlockingTransport`, optional `LegoFlowTransport`).

## Module Layout

| Module | Role |
|--------|------|
| `mdb-sql-bridge` | Core bridge: `TrackingTable`, schema, engine variants. No networking code |
| `mdb-sql-server-impl` | PG wire v3 TCP server + `NetworkTransport` abstraction. No SQL logic |
| `mdb-sql-integration` | End-to-end integration tests (no production code) |
| `mdb-sql-benchmarks` | JFR-based performance benchmarks (surefire `*Benchmark` tests) |
| `mdb-nosql-bridge` | MDB-backed NoSQL engine — mirrors pex-nosql onto MDB storage |
| `mdb-nosql-integration` | NoSQL integration tests (no production code) |
| `mdb-sql-demos` | Usage examples and scenario demonstrations (Gradle reactor only; excluded from publishing) |

Dependency flow (all `compile` scope unless noted):

```mermaid
graph LR
    bench[mdb-sql-benchmarks]
    integ[mdb-sql-integration]
    srv[mdb-sql-server-impl]
    br[mdb-sql-bridge]
    nsq[mdb-nosql-bridge]
    demos[mdb-sql-demos]
    bench -- test --> integ
    integ --> br
    integ --> srv
    srv --> br
    nsq -- pex-nosql --> br
    demos --> br
    demos --> srv
    demos --> nsq
```

## Component Split and Rationale

### mdb-sql-bridge

**Role**: Everything between MDB storage APIs and PEX-SQL's in-memory model. Contains no networking code.

**Why separate?** MDB and PEX-SQL are independent libraries. The bridge must not bleed networking or wire-protocol knowledge into the SQL execution layer, nor expose MDB internals to the test layer.

| Component | Responsibility | Design Choice |
|-----------|---------------|---------------|
| `TrackingTable` | Dual-write (PEX in-memory + MDB RowStore) with lazy hash index | Subclassing PEX `Table` lets the bridge intercept DML without modifying PEX. Hash index is built lazily (first `lookupByIndex` call) to avoid cost on tables that never use ON CONFLICT. |
| `MdbBackedSchema` | Lazy loading of MDB table descriptors into PEX schema | Tables are loaded on first `getTable()` call; `hasTable()` checks only in-memory to avoid false positives after DROP TABLE (MDB has no descriptor delete API). |
| `MdbSqlDatabase` | PEX `InMemoryDatabase` subclass with MDB schema, batch execution, ON CONFLICT early-out, temp tables | Extending `InMemoryDatabase` is the minimal coupling; all PEX executors (DDL, DML, OLAP) continue to work. |
| `MdbDialectDatabase` | Compositional wrapper: `MdbSqlDatabase` + `DialectDatabase` | Composition instead of inheritance: `DialectDatabase` needs `Database` reference; this avoids diamond inheritance. |
| `OlapMdbDatabase` | Compositional wrapper: `MdbSqlDatabase` + `OlapDatabase` | Same rationale as above. OLAP first-tries the OLAP parser; falls back to standard engine for DDL/DML. |
| `StreamingMdbDatabase` | Compositional wrapper: `MdbSqlDatabase` + `StreamSimulator` | Streaming SQL is dispatched to `StreamSimulator`; plain SQL to `MdbSqlDatabase`. |
| `DialectEngineFactory` | Single creation entry point | Centralises RowStore/SchemaView/SchemaEditor wiring; prevents duplicate instantiation of these singletons. |
| `SqlTypeConversions` | Centralised PEX↔MDB value conversions | Single class for all type mapping prevents scattered `instanceof` checks across the codebase. |
| `MdbSchemaAdapter` | PEX `Column` ↔ MDB `ColumnDescriptor` conversion | Separate from `SqlTypeConversions` because it deals with metadata (column definitions) not data values. |
| `MdbDdlBridge` | DDL notification relay from external MDB clients | Implements `SchemaChangeListener`; keeps PEX schema in sync when MDB schema is changed outside SQL. |
| `MdbPredicateTranslator` | WHERE predicate → MDB `FragmentSearchRequest` | Exists for predicate push-down (not yet wired into query path; see Known Limitations). |
| `SqlTransaction` | Unified commit/rollback across MDB and PEX transaction managers | PEX commits first (applies in-memory change-log), then MDB commits (flushes fragments). Rollback is reversed. |
| Distributed classes | `DistributedSqlNode`, `TxAwareRemoteFragmentStore`, `AutoMaterializingFragmentStore`, `RemoteTransactionManager`, `RemoteAutoCommitRowStore`, `DistributedSqlTransactionManager` | Distributed support is isolated in a group of classes; standalone mode does not instantiate any of them. |

### mdb-sql-server-impl

**Role**: PostgreSQL wire protocol v3 TCP server. Translates network bytes into SQL strings and delegates to bridge classes. Contains no SQL logic.

| Component | Responsibility |
|-----------|---------------|
| `NetworkTransport` | Interface abstracting TCP accept loop from session creation |
| `BlockingTransport` | Default: `ServerSocketChannel` + `Executors.newVirtualThreadPerTaskExecutor()` |
| `LegoFlowTransport` | lego-flow `ServiceContext` integration; records stats in `ProcessorStatistics` |
| `SocketDataChannel` | Bridges Java NIO `SocketChannel` to lego-flow's `DataChannel` |
| `ConnectionHandler` | Functional interface; called once per accepted connection |
| `MdbSqlServer` | Lifecycle manager: creates transport, creates `PgWireSession` per connection |
| `PgWireSession` | Per-connection PG wire v3 state machine (startup, simple query, extended query) |
| `PgTypeMapper` | MDB `ColumnType` → PG OID; value serialization for wire format |
| `MdbSqlServerConfig` | Immutable config with builder pattern |

### mdb-sql-nosql-bridge

**Role**: The NoSQL counterpart of the SQL bridge — mirrors pex-nosql (document store with MongoDB and Cassandra dialects) onto MDB fragment storage. `TrackingNoSqlCollection` tracks modified document `_id`s for partial-fragment analysis (mirrors `TrackingTable`); `MdbCollectionSerializer` serializes `List<Document>` to/from binary fragments; `SimpleJson` is the dependency-free JSON parser/serializer. `NoSqlDialectFactory` is the public API (mirrors `DialectEngineFactory`).

## Key Design Decisions (with Rationale)

### 1. Row ID as a single `long`

SQL uses `long rowId`; MDB decomposes this into `(fragmentId, rowIndex)` internally. The bridge owns this decomposition in `ColumnStoreRowStore`. This keeps PEX completely unaware of MDB's fragmented storage model.

### 2. Temporal types stored as `LONG` in MDB

DATE → epoch days, TIMESTAMP → epoch ms, TIME → ms since midnight. This avoids adding temporal column types to MDB (which only has INT, LONG, DOUBLE, DECIMAL, TEXT, CHAR, BYTE, BOOLEAN, REFERENCE, BYTE_ARRAY). Centralised in `SqlTypeConversions`.

### 3. Lazy hash index in `TrackingTable`

The index is built on the first `lookupByIndex()` call rather than on `addRow()`. Rationale: the index cost is only paid when a caller (ON CONFLICT detection) actually needs it. Tables that are only read or inserted without conflict checks never pay the build cost.

NULL values are excluded from the index (NULL cannot conflict). The index covers all columns, not just NOT NULL — the nullability constraint was previously applied but removed because PEX does not always set `nullable = false` consistently for `NOT NULL` columns, causing the early-out to be silently skipped.

### 4. ON CONFLICT DO NOTHING early-out intercepts before dialect executor

The interception in `MdbDialectDatabase.execute()` (and `MdbSqlDatabase.tryOnConflictDoNothingEarlyOut()`) fires *before* the PEX dialect executor. Rationale: MDB's `RowStore` does not enforce uniqueness; a plain INSERT into MDB with a duplicate value would succeed. The early-out returns `DmlResult(0)` if the hash index finds a conflicting row; if the index is unavailable, execution falls through to the dialect executor (which may or may not handle it natively).

### 5. `executeBatch` delegates to PEX's `InMemoryDatabase.executeBatch`

MDB-SQL's `executeBatch` is a thin delegation to PEX's parse-once/stream-lazily implementation. No bridge code handles batch parsing itself. The PG wire extended-query pipeline (`PgWireSession`) accumulates `Bind` parameter arrays and flushes at `Sync` via a single `executeBatch` call.

### 6. Temp tables in `_temp` namespace with public-schema registration

Temp tables are created in MDB's `_temp` namespace (via `tempSchema`) but also registered in the public-schema in-memory map (without an MDB descriptor in the public namespace). This allows DML statements to resolve temp table names without any `_temp.` prefix. On COMMIT or ROLLBACK, `cleanupTempTables()` removes the MDB `_temp` table and the public in-memory reference. `MdbBackedSchema.removeFromMemoryOnly()` exists for this purpose (removes from in-memory only, no MDB `dropTable` call).

### 7. FK guard: permanent→temp blocked, temp→permanent allowed

Enforced in `MdbSqlDatabase.execute()` before dispatching. Rationale: a permanent table with an FK into a session-scoped temp table would become invalid when the session ends. The reverse (temp→permanent) is safe.

### 8. NetworkTransport decoupling

`MdbSqlServer` accepts a `NetworkTransport` injection point. `ConnectionHandler` is a functional interface that only receives a `DataChannel`. This means the transport layer knows nothing about PG wire protocol; the server knows nothing about the socket.

### 9. Distributed: `AutoMaterializingFragmentStore` for immediate master read visibility

`FileFragmentStore.commitDelta` creates a snapshot but does NOT update `_live`. SQL reads use snapshot `""` (live). The `AutoMaterializingFragmentStore` override calls `materializeSnapshot(mergedSnapshot, "")` after each commit, so remote-pushed data is immediately visible on master.

## Known Limitations and Open Proposals

### 1. `MdbPredicateTranslator` is not wired into the query path

The class exists and is correct but is never called during a SELECT. WHERE filtering is done entirely in PEX memory. This means MDB's columnar index capabilities are unused. **Proposal**: Wire `MdbPredicateTranslator` into `MdbBackedSchema.getTable()` or a new `MdbBackedSchema.getRows(predicate)` method so that the PEX executor can request pre-filtered rows from MDB.

### 2. `MdbSchemaAdapter.toSqlDataType()` uses `ColumnType.LONG` for both `BIGINT` and `TIMESTAMP/DATE`

When an MDB column has `type = LONG` with no `sqlTypeName`, it maps to `SqlDataType.BIGINT`. This is correct for numeric longs but loses temporal semantics for stored dates/timestamps. `SqlTypeConversions.toPexValue` handles the distinction correctly via `SqlDataType` — but only if the correct `SqlDataType` is known. If a table is loaded from MDB after a server restart and the MDB descriptor lacks a `sqlTypeName`, temporal columns will be presented as `BIGINT`. **Proposal**: Always persist `sqlTypeName` in the MDB `ColumnDescriptor` when creating tables via `MdbSchemaAdapter.toColumnDescriptor`.

### 3. `MdbBackedSchema.hasTable()` only checks in-memory

Intentional to avoid false positives after DROP TABLE (MDB has no descriptor deletion). However, this means a fresh server restart will not see existing tables until `getTable()` is called (lazy load). **Ambiguity**: if `hasTable()` is used before `getTable()` in PEX executor logic, tables may be reported as absent when they exist in MDB. **Proposal**: Document this invariant clearly and add a `loadAll()` method for eager pre-loading in server startup.

### 4. `ON CONFLICT DO NOTHING` only supports single-row VALUES clauses

`checkConflictViaIndex()` uses simple regex to parse `VALUES (...)` and extracts only one row. Multi-row `INSERT INTO t (a) VALUES (1), (2), (3)` is not early-outed. The conflict check returns `null` (fall-through) for multi-row INSERTs, which may result in unexpected duplicates if the dialect executor also doesn't handle them. **Proposal**: Extend the parser to handle multi-row VALUES and check each row against the hash index.

### 5. No unique constraint enforcement at the SQL level

PEX-SQL and MDB do not enforce `UNIQUE` or `PRIMARY KEY` constraints at the storage level. The ON CONFLICT hash-index early-out is a workaround. If a row is inserted without the ON CONFLICT clause with a duplicate key, the table will have duplicates silently. **Proposal**: Add constraint checking in `TrackingTable.addRow()` for indexed columns declared as PK or UNIQUE.

### 6. `PgWireSession` extended-query batch pipeline accumulates all Bind params in memory

`batchParams` is a `List<Object[]>` that grows until `Sync`. For very large batches over a slow network, this increases memory pressure on the server side. **Proposal**: Stream parameters through a blocking queue or bounded buffer to allow streaming consumption even before Sync arrives.

### 7. `MdbDdlBridge` is instantiated but not registered in the standard path

`MdbDdlBridge` implements `SchemaChangeListener` but there is no code in `DialectEngineFactory` or `MdbSqlDatabase` that registers it with an MDB `SchemaChangePublisher`. It exists as infrastructure for external DDL notifications but is currently dead code in the standard path. **Proposal**: Either register it or remove it from `DialectEngineFactory`; document clearly that it is for external MDB DDL notifications only.

### 8. `MdbSqlServerConfig` passes `null` for `txManager` in the standard path

The `DialectEngineFactory.oltp()` convenience overloads accept `null` for `TransactionManager`. When `null`, `MdbSqlDatabase.beginTransaction()` throws `NullPointerException`. The `PgWireSession` handles `BEGIN`/`COMMIT`/`ROLLBACK` in a try-catch and logs failures, so this is silently swallowed in the server. **Proposal**: Provide a no-op or `TransactionManagerImpl`-backed default in `MdbSqlServerConfig` when no `txManager` is supplied.

### 9. No TLS, no prepared-statement cache

The PG wire protocol is plaintext (unsuitable for production without a TLS terminator); simple queries re-parse SQL on every statement (extended-query mode caches only the template).

## Related Documents

- [`doc/REQUIREMENTS.md`](REQUIREMENTS.md) — full commit history with requirements and design decisions per commit
- [`doc/DISTRIBUTED.md`](DISTRIBUTED.md) — distributed architecture guide
- [`doc/BENCHMARK_RESULTS.md`](BENCHMARK_RESULTS.md) — benchmark measurements and analysis
- [`doc/COMPLIANCE.md`](COMPLIANCE.md) — SQL dialect compliance matrix + pinned spec references
- [`doc/NOSQL_COMPLIANCE.md`](NOSQL_COMPLIANCE.md) — NoSQL dialect compliance matrix
