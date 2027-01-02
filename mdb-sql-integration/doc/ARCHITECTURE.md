# mdb-sql-integration — Architecture

> Part of the [MDB-SQL project](../../doc/ARCHITECTURE.md).

## Purpose

End-to-end integration tests. No production code. All tests use `InMemoryFragmentStore` (volatile, no disk I/O) so they run fast and have no filesystem side-effects.

## Test Classes

| Test Class | Scope |
|-----------|-------|
| `IntegrationTestBase` | Base class: sets up `MdbDialectDatabase` (POSTGRESQL) before each test |
| `DdlDmlBasicTest` | CREATE TABLE, INSERT, UPDATE, DELETE |
| `SelectQueryTest` | WHERE, JOIN, GROUP BY, ORDER BY |
| `OlapTest` | Window functions (ROW_NUMBER), CTEs, ROLLUP |
| `DialectTest` | PostgreSQL RETURNING, MySQL ON DUPLICATE KEY, Oracle NVL |
| `BatchInsertTest` | Stream batch 5k rows, lazy stream 200 rows, batch with DEFAULT, ON CONFLICT DO NOTHING |
| `DefaultValueTest` | DEFAULT int, DEFAULT string, CURRENT_TIMESTAMP, NULL override, roundtrip |
| `TemporaryNamespaceTest` | CREATE TEMP TABLE, cleanup on commit/rollback, FK guards, MSSQL #table, Oracle GTT |
| `DistributedSqlTest` | Master DDL/DML, remote→master delta, GROUP BY on both nodes, VACUUM error, multiple remote inserts, role check |
| `NetworkTransportTest` | Startup handshake, DDL/DML roundtrip, multiple queries, port/state, error recovery — parameterised over `BlockingTransport` and `LegoFlowTransport` |
| `PgWireProtocolTest` | Simple query, CREATE/INSERT/SELECT, extended query batch, BEGIN/COMMIT, ROLLBACK, error + recovery, aggregation, LegoFlow stats |
| `SqlDialectComplianceTest` | Cross-dialect compliance matrix (see [doc/COMPLIANCE.md](../../doc/COMPLIANCE.md)) |
| `PartialFragmentTest` | Sparse-update / partial-fragment encoding paths |

### Helper Classes

- `MinimalPgClient` — hand-rolled PG wire v3 client (no JDBC dependency). Used by `NetworkTransportTest`, `PgWireProtocolTest`, and `DistributedSqlTest` for wire-protocol-level assertions.

## Base Class Setup

`IntegrationTestBase` creates:
- `InMemoryFragmentStore` — volatile MDB storage
- `FileTableDescriptorStore` in `@TempDir` — schema metadata
- `MdbDialectDatabase` via `DialectEngineFactory.oltp()` with POSTGRESQL dialect

Tests that need different dialects call `dialectFor(DialectType)` which wraps the same `MdbSqlDatabase` in a new `MdbDialectDatabase` with the requested dialect.

Tests that need OLAP create `OlapMdbDatabase` from `dialectDb.mdbDatabase()` directly.

## Key Design Choices

1. **`InMemoryFragmentStore`** — avoids I/O; tests are isolated by `@TempDir` for schema.
2. **`MinimalPgClient`** — avoids JDBC dependency in test scope; provides cleaner assertions on wire-protocol semantics.
3. **`DistributedSqlTest` uses `@TempDir` for each node** — `masterDir`, `remoteDir`, `schemaDir` are separate; `schemaDir` is shared to simulate a shared schema registry.
