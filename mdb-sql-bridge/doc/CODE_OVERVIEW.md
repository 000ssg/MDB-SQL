# mdb-sql-bridge — Code Overview

> Part of the [MDB-SQL project](../../doc/CODE_OVERVIEW.md).

---

## Purpose

`mdb-sql-bridge` is the core module that connects MDB (columnar storage engine) to PEX-SQL (in-memory query engine). It contains no networking code; that lives in `mdb-sql-server`.

---

## Component Map

```
mdb-sql-bridge/
└── src/main/java/ssg/mdb/sql/bridge/
    ├── TrackingTable.java                 ← PEX Table + MDB RowStore dual-write + hash index
    ├── MdbBackedSchema.java               ← PEX Schema + lazy MDB load + DDL sync
    ├── MdbSqlDatabase.java                ← PEX InMemoryDatabase + batch exec + temp tables + ON CONFLICT
    ├── MdbDialectDatabase.java            ← MdbSqlDatabase + DialectDatabase (compositional)
    ├── OlapMdbDatabase.java               ← MdbSqlDatabase + OlapDatabase (compositional)
    ├── StreamingMdbDatabase.java          ← MdbSqlDatabase + StreamSimulator (compositional)
    ├── MdbEngineSet.java                  ← holder for oltp + olap + streaming sharing one store
    ├── DialectEngineFactory.java          ← single creation entry point for all engine variants
    ├── SqlTypeConversions.java            ← centralised PEX↔MDB value conversions
    ├── MdbSchemaAdapter.java              ← MDB ColumnDescriptor ↔ PEX Column conversion
    ├── MdbDdlBridge.java                  ← SchemaChangeListener: syncs external DDL into PEX schema
    ├── MdbPredicateTranslator.java        ← WHERE predicate → MDB FragmentSearchRequest (not yet wired)
    ├── SqlTransaction.java                ← coordinated MDB+PEX commit/rollback/savepoint
    ├── DistributedSqlNode.java            ← cluster coordination (MASTER/REMOTE)
    ├── DistributedSqlTransactionManager.java ← wraps TransactionManagerImpl, translates remote exceptions
    ├── TxAwareRemoteFragmentStore.java    ← remote store: auto-commit or tx-batched delta push
    ├── AutoMaterializingFragmentStore.java ← master store: materializes deltas into _live after commit
    ├── RemoteTransactionManager.java      ← explicit-tx commit via commitDelta for remote nodes
    └── RemoteAutoCommitRowStore.java      ← RowStore decorator for per-row auto-commit on remote
```

---

## Data Flow

### Write Path (INSERT)

```
SQL text
  → PgWireSession / MdbDialectDatabase.execute()
    → [optional] tryOnConflictDoNothingEarlyOut()  ← uses TrackingTable hash index
    → DialectDatabase.execute() (PEX dialect)
      → InMemoryDatabase.execute(SqlNode)
        → PEX DML executor → Table.addRow(Row)
          → TrackingTable.addRow(Row)
            ├── super.addRow(Row)          ← PEX in-memory state
            ├── RowStore.insertRow()       ← MDB column store
            └── indexAddRow()             ← maintains hash index
```

### Read Path (SELECT)

```
SQL text
  → PEX SQL executor
    → Schema.getTable(name)
      → MdbBackedSchema.getTable(name)
        └── [if not loaded] loadFromMdb()   ← RowStore.scanRows() + SqlTypeConversions.toPexValue()
    → in-memory Row scan / filter
    → result set → PgTypeMapper.formatValue() → wire bytes
```

---

## Key Classes

### TrackingTable

Subclasses PEX `Table`. Every DML mutation mirrors to MDB. On insert, the new MDB row ID is stored in an `IdentityHashMap<Row, Long>` for later updates/deletes.

**Hash index**: A `ConcurrentHashMap<String, Map<Object, List<Long>>>` (column → value → rowIds) built lazily on first `lookupByIndex()` call. NULL values are excluded. The index is maintained incrementally on `addRow`/`removeRow`/`updateRow`.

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

---

## Unit Tests

| Test Class | Tests | Coverage |
|-----------|-------|---------|
| `SqlTypeConversionsTest` | 42 | All conversion methods: DATE/TIMESTAMP/TIME, toMdbValue, toPexValue |
| `MdbSchemaAdapterTest` | 21 | toSqlDataType, toColumns, toColumnDescriptor, toTableDescriptor |
| `TrackingTableTest` | 12 | Hash index CRUD, ON CONFLICT early-out, nullable columns |
| `DialectEngineFactoryTest` | 8 | core, oltp, olap, streaming, mixed, namespace isolation |
| `SqlTransactionTest` | 9 | beginTransaction, commit, rollback, savepoints, multiple sessions |
| **Total** | **92** | |

---

## Known Issues and Proposals

See [root CODE_OVERVIEW.md](../../doc/CODE_OVERVIEW.md#inconsistencies-inefficiencies-and-ambiguities-found) for the full list. Bridge-specific issues:

1. **`MdbPredicateTranslator` not wired** — exists but never called; predicate push-down not active.
2. **Missing `sqlTypeName` on write** — temporal types may lose their SQL type name if not explicitly set on the MDB descriptor.
3. **ON CONFLICT only handles single-row VALUES** — multi-row `VALUES (1), (2)` are not conflict-checked.
4. **No unique/PK constraint enforcement** — duplicate rows can be inserted without ON CONFLICT clause.
