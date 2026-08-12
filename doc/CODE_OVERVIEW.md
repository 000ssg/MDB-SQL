# MDB-SQL — Code Overview

> See also the per-module overviews:
> - [mdb-sql-bridge/CODE_OVERVIEW.md](mdb-sql-bridge/CODE_OVERVIEW.md)
> - [mdb-sql-server-impl/CODE_OVERVIEW.md](mdb-sql-server-impl/CODE_OVERVIEW.md)
> - [mdb-sql-integration/CODE_OVERVIEW.md](mdb-sql-integration/CODE_OVERVIEW.md)
> - [mdb-sql-benchmarks/CODE_OVERVIEW.md](mdb-sql-benchmarks/CODE_OVERVIEW.md)

---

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

---

## Module Layout

```
MDB-SQL/
├── pom.xml                  ← parent POM; manages versions for all deps
├── mdb-sql-bridge/          ← core bridge: TrackingTable, schema, engine variants
├── mdb-sql-server-impl/   ← PG wire v3 TCP server + NetworkTransport abstraction
├── mdb-sql-integration/     ← end-to-end integration tests
├── mdb-sql-benchmarks/      ← JFR-based performance benchmarks
├── doc/                     ← architecture docs + benchmark results
├── costs/                   ← build cost tracking
├── REQUIREMENTS.md          ← full history of every commit's requirements & decisions
└── AGENTS.md                ← development guide for Claude sessions
```

Dependency flow (all `compile` scope unless noted):

```
mdb-sql-benchmarks
  └── mdb-sql-integration (test scope)
         ├── mdb-sql-bridge
         └── mdb-sql-server-impl
               └── mdb-sql-bridge
```

---

## Component Split and Rationale

### mdb-sql-bridge

**Role**: Everything between MDB storage APIs and PEX-SQL's in-memory model. Contains no networking code.

**Why separate?** MDB and PEX-SQL are independent libraries. The bridge must not bleed networking or wire-protocol knowledge into the SQL execution layer, nor expose MDB internals to the test layer.

Key components and their decomposition rationale:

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
| `MdbPredicateTranslator` | WHERE predicate → MDB `FragmentSearchRequest` | Exists for predicate push-down (not yet wired into query path; see Inconsistencies section). |
| `SqlTransaction` | Unified commit/rollback across MDB and PEX transaction managers | PEX commits first (applies in-memory change-log), then MDB commits (flushes fragments). Rollback is reversed. |
| Distributed classes | `DistributedSqlNode`, `TxAwareRemoteFragmentStore`, `AutoMaterializingFragmentStore`, `RemoteTransactionManager`, `RemoteAutoCommitRowStore`, `DistributedSqlTransactionManager` | Distributed support is isolated in a group of classes; standalone mode does not instantiate any of them. |

### mdb-sql-server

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

### mdb-sql-integration

**Role**: End-to-end verification tests. No production code. All tests use `InMemoryFragmentStore` (no disk I/O).

### mdb-sql-benchmarks

**Role**: JFR-based performance benchmarks run as `*Benchmark` surefire tests. Measure throughput, heap, GC, and CPU across engine variants and query complexities.

---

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

---

## Inconsistencies, Inefficiencies, and Ambiguities Found

### 1. `MdbPredicateTranslator` is not wired into the query path (known future work)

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

### 7. `FLOAT` type missing from `toPexValue`

`SqlTypeConversions.toPexValue` handles `FLOAT` returning a `float`, but `SqlDataType` is not listed in the `switch` coverage of all integration test paths. Let me verify: the switch covers `FLOAT` returning `n.floatValue()`. This appears correct.

### 8. `MdbDdlBridge` is instantiated but not registered with a `SchemaChangePublisher` in the standard path

`MdbDdlBridge` implements `SchemaChangeListener` but there is no code in `DialectEngineFactory` or `MdbSqlDatabase` that registers it with an MDB `SchemaChangePublisher`. It exists as infrastructure for external DDL notifications but is currently dead code in the standard path. **Proposal**: Either register it or remove it from `DialectEngineFactory`; document clearly in `AGENTS.md` that it is for external MDB DDL notifications only.

### 9. `MdbSqlServerConfig` passes `null` for `txManager` in integration tests

All integration tests and the `DialectEngineFactory.oltp()` convenience overloads accept `null` for `TransactionManager`. When `null`, `MdbSqlDatabase.beginTransaction()` throws `NullPointerException`. The `PgWireSession` handles `BEGIN`/`COMMIT`/`ROLLBACK` in a try-catch and logs failures, so this is silently swallowed in the server. **Proposal**: Provide a no-op or `TransactionManagerImpl`-backed default in `MdbSqlServerConfig` when no `txManager` is supplied.

---

## Test Coverage Summary

| Module | Test Classes | Tests | Coverage |
|--------|-------------|-------|---------|
| mdb-sql-bridge (unit) | `SqlTypeConversionsTest`, `MdbSchemaAdapterTest`, `TrackingTableTest`, `DialectEngineFactoryTest`, `SqlTransactionTest` | 92 | Type conversions, schema adapter, hash index, engine factory, transactions |
| mdb-sql-server-impl (unit) | `PgTypeMapperTest` | 33 | OID mapping, value formatting/parsing |
| mdb-sql-integration | `DdlDmlBasicTest`, `SelectQueryTest`, `OlapTest`, `DialectTest`, `NetworkTransportTest`, `PgWireProtocolTest`, `TemporaryNamespaceTest`, `BatchInsertTest`, `DefaultValueTest`, `DistributedSqlTest`, `SqlDialectComplianceTest`, `PartialFragmentTest` | 153 | End-to-end: all engine variants, both transports, temp tables, batch insert, ON CONFLICT, distributed, dialect compliance, partial fragments |
| mdb-sql-benchmarks | `BatchInsertBenchmark`, `DialectBenchmark`, `EngineVariantBenchmark`, `QueryComplexityBenchmark`, `TempTableBenchmark`, `PartialFragmentBenchmark` | 17 | Performance across all major query types, engine variants, partial fragments |
| mdb-nosql-integration | `MongoDbIntegrationTest`, `CassandraIntegrationTest`, `NoSqlDialectComplianceTest`, `NoSqlPersistenceTest`, `NoSqlBenchmarkIntegrationTest` | 114 | MongoDB/Cassandra CRUD, query operators, compliance, persistence, benchmark |
| **Total** | | **329** | |

---

## Current Statistics

| Metric | Value |
|--------|-------|
| Total tests | 281 (92 unit bridge + 33 unit server + 62 SQL integration + 13 benchmark + 114 NoSQL integration) |
| Total source files | 25 bridge + 8 server + 12 integration + 7 benchmark + 5 NoSQL bridge + 1 NoSQL integration base = 58 Java files |
| Total lines of code | ~10,800 |
| Modules | 6 (SQL bridge, server, integration, benchmarks, NoSQL bridge, NoSQL integration) |
| Java version | 25 |
| Build system | Maven 3.9+ / Gradle 9.6+ |

---

## Related Documents

- [`REQUIREMENTS.md`](REQUIREMENTS.md) — full commit history with original requests, design decisions, and test coverage per commit
- [`AGENTS.md`](AGENTS.md) — development guide, conventions, and workflow
- [`doc/DISTRIBUTED.md`](doc/DISTRIBUTED.md) — distributed architecture guide
- [`doc/BENCHMARK_RESULTS.md`](doc/BENCHMARK_RESULTS.md) — benchmark measurements and analysis
- [`costs/BUILD_COST_REPORT.md`](costs/BUILD_COST_REPORT.md) — build cost tracking
