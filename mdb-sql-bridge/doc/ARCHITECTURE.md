# mdb-sql-bridge — Architecture

> Part of the [MDB-SQL project](../../doc/ARCHITECTURE.md).

## Purpose

`mdb-sql-bridge` is the core module that connects MDB (columnar storage engine) to PEX-SQL (in-memory query engine). It contains no networking code; that lives in `mdb-sql-server-impl`.

## Components

| Class | Role |
|-------|------|
| `TrackingTable` | PEX `Table` + MDB `RowStore` dual-write + lazy hash index |
| `MdbBackedSchema` | PEX `Schema` + lazy MDB load + DDL sync |
| `MdbSqlDatabase` | PEX `InMemoryDatabase` + batch exec + temp tables + ON CONFLICT early-out |
| `MdbDialectDatabase` | `MdbSqlDatabase` + `DialectDatabase` (compositional) |
| `OlapMdbDatabase` | `MdbSqlDatabase` + `OlapDatabase` (compositional) |
| `StreamingMdbDatabase` | `MdbSqlDatabase` + `StreamSimulator` (compositional) |
| `MdbEngineSet` | holder for oltp + olap + streaming sharing one store |
| `DialectEngineFactory` | single creation entry point for all engine variants |
| `SqlTypeConversions` | centralised PEX↔MDB value conversions |
| `MdbSchemaAdapter` | MDB `ColumnDescriptor` ↔ PEX `Column` conversion |
| `MdbDdlBridge` | `SchemaChangeListener`: syncs external DDL into PEX schema |
| `MdbPredicateTranslator` | WHERE predicate → MDB `FragmentSearchRequest` (not yet wired) |
| `SqlTransaction` | coordinated MDB+PEX commit/rollback/savepoint |
| `DistributedSqlNode` | cluster coordination (MASTER/REMOTE) |
| `DistributedSqlTransactionManager` | wraps `TransactionManagerImpl`, translates remote exceptions |
| `TxAwareRemoteFragmentStore` | remote store: auto-commit or tx-batched delta push |
| `AutoMaterializingFragmentStore` | master store: materializes deltas into `_live` after commit |
| `RemoteTransactionManager` | explicit-tx commit via `commitDelta` for remote nodes |
| `RemoteAutoCommitRowStore` | `RowStore` decorator for per-row auto-commit on remote |

## Data Flow

### Write path (INSERT)

```mermaid
graph TD
    A[SQL text] --> B[PgWireSession / MdbDialectDatabase.execute]
    B --> C[tryOnConflictDoNothingEarlyOut — TrackingTable hash index]
    C --> D[DialectDatabase.execute — PEX dialect]
    D --> E[InMemoryDatabase.execute SqlNode]
    E --> F[PEX DML executor → Table.addRow]
    F --> G[TrackingTable.addRow]
    G --> H[super.addRow — PEX in-memory state]
    G --> I[RowStore.insertRow — MDB column store]
    G --> J[indexAddRow — maintains hash index]
```

### Read path (SELECT)

```mermaid
graph TD
    A[SQL text] --> B[PEX SQL executor]
    B --> C[Schema.getTable]
    C --> D[MdbBackedSchema.getTable]
    D --> E[loadFromMdb — RowStore.scanRows + SqlTypeConversions.toPexValue — if not loaded]
    E --> F[in-memory Row scan / filter]
    F --> G[result set → PgTypeMapper.formatValue → wire bytes]
```

## Key Classes

### TrackingTable

Subclasses PEX `Table`. Every DML mutation mirrors to MDB. On insert, the new MDB row ID is stored in an `IdentityHashMap<Row, Long>` for later updates/deletes.

**Hash index**: a `ConcurrentHashMap<String, Map<Object, List<Long>>>` (column → value → rowIds) built lazily on first `lookupByIndex()` call. NULL values are excluded. The index is maintained incrementally on `addRow`/`removeRow`/`updateRow`.

### MdbSqlDatabase

The central bridge class. Inherits from PEX `InMemoryDatabase` using the `Schema`-accepting constructor to inject `MdbBackedSchema` as the default schema.

Important additions over `InMemoryDatabase`:
- `executeBatch(String, Stream<Object[]>)` — delegates to PEX for parse-once batch
- `tryOnConflictDoNothingEarlyOut(String)` — hash-index conflict check
- `execute(SqlNode)` — intercepts `CreateTableNode(isTemporary=true)` for `_temp` routing
- `beginTransaction(IsolationLevel)` — coordinates MDB + PEX tx managers
- `cleanupTempTables()` — removes temp tables on COMMIT/ROLLBACK

### DialectEngineFactory

The only class that should be used to create engines. Creates `ColumnStoreRowStore`, `MdbSchemaView`, and `MdbSchemaEditor` from `FragmentStore` + `TableDescriptorStore` and wires them into the appropriate database class.

## Test Suites

Tests are in `src/test/java/ssg/mdb/sql/bridge/`:
- `SqlTypeConversionsTest` — all conversion methods: DATE/TIMESTAMP/TIME, `toMdbValue`, `toPexValue`
- `MdbSchemaAdapterTest` — `toSqlDataType`, `toColumns`, `toColumnDescriptor`, `toTableDescriptor`
- `TrackingTableTest` — hash index CRUD, ON CONFLICT early-out, nullable columns
- `DialectEngineFactoryTest` — core, oltp, olap, streaming, mixed, namespace isolation
- `SqlTransactionTest` — beginTransaction, commit, rollback, savepoints, multiple sessions

## Known Issues

See [root ARCHITECTURE.md — Known Limitations](../../doc/ARCHITECTURE.md#known-limitations-and-open-proposals) for the full list. Bridge-specific:

1. **`MdbPredicateTranslator` not wired** — exists but never called; predicate push-down not active.
2. **Missing `sqlTypeName` on write** — temporal types may lose their SQL type name if not explicitly set on the MDB descriptor.
3. **ON CONFLICT only handles single-row VALUES** — multi-row `VALUES (1), (2)` are not conflict-checked.
4. **No unique/PK constraint enforcement** — duplicate rows can be inserted without ON CONFLICT clause.
