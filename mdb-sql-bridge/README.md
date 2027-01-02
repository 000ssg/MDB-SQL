# mdb-sql-bridge

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 129](https://img.shields.io/badge/tests-129-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

Core bridge module connecting MDB (columnar store) to PEX-SQL (in-memory SQL engine). Provides engine variants for OLTP, OLAP, streaming, and multi-dialect SQL, all backed by MDB storage.

> **Architecture and design details**: [ARCHITECTURE.md](doc/ARCHITECTURE.md)

---

## Purpose

This module implements the bridge layer between two independent systems:

- **MDB** — a columnar Java/C++ database engine with fragments, row stores, and JSON-backed schema descriptors
- **PEX-SQL** — an in-memory SQL engine with full DML/DDL, OLAP extensions, streaming, and multi-dialect support

The bridge enables SQL queries to read from and write to MDB column storage while using PEX-SQL as the query engine.

---

## Key Classes

### TrackingTable

Extends PEX `Table`. Every DML mutation (addRow, removeRow, updateRow) is executed on both the PEX in-memory table and mirrored to MDB via `RowStore`. This dual-write keeps MDB durable and PEX as the query-side cache.

```java
// TrackingTable is created automatically by MdbBackedSchema
// when a table is loaded or created
```

### MdbBackedSchema

Extends PEX `Schema`. Backed by an MDB namespace. Lazy-loads table definitions from MDB `TableDescriptor` on first access. When `DialectEngineFactory` creates a new engine, it wraps the MDB namespace in an `MdbBackedSchema`.

### MdbSqlDatabase

Extends PEX `InMemoryDatabase`. Uses `MdbBackedSchema` instead of the default in-memory schema. This is the base class for all MDB-backed database variants.

### MdbDialectDatabase

Wraps both `MdbSqlDatabase` and PEX `DialectDatabase`. Delegates SQL execution to `DialectDatabase` (with Oracle, MySQL, MSSQL, or PostgreSQL dialect enabled) while routing storage through MDB.

### OlapMdbDatabase

Wraps both `MdbSqlDatabase` and PEX `OlapDatabase`. Adds window functions (14+), recursive and non-recursive CTEs, ROLLUP/CUBE/GROUPING SETS, MERGE, and PIVOT/UNPIVOT.

### StreamingMdbDatabase

Wraps both `MdbSqlDatabase` and PEX `StreamSimulator`. Adds CREATE STREAM, tumbling/hopping/sliding/session windows, watermark-based window closure, and stream-to-table joins.

### DialectEngineFactory

The single entry point for creating engine instances — static factory methods built from the MDB storage primitives (`FragmentStore`, `TableDescriptorStore`, transaction manager, base path). Engines created over the same `FragmentStore` share MDB storage but operate over their own namespaces.

```java
FragmentStore store = ...;                 // e.g. InMemoryFragmentStore
TableDescriptorStore descriptors = ...;    // e.g. FileTableDescriptorStore
TransactionManager txManager = ...;        // null = none
Path basePath = Path.of("/data/mdb");

// OLTP engine (dialect-aware: Oracle, MySQL, PostgreSQL, MSSQL)
var pg = DialectEngineFactory.oltp(store, descriptors, txManager, basePath,
        "public", DialectDatabase.DialectType.POSTGRESQL);

// OLAP engine (window functions, CTEs, ROLLUP)
var olap = DialectEngineFactory.olap(store, descriptors, txManager, basePath, "olap_ns");

// Streaming engine
var stream = DialectEngineFactory.streaming(store, descriptors, txManager, basePath, "stream_ns");

// All three flavours sharing one store over separate namespaces
var engineSet = DialectEngineFactory.mixed(store, descriptors, txManager, basePath,
        "oltp_ns", "olap_ns", "stream_ns",
        DialectDatabase.DialectType.POSTGRESQL);
```

### MdbEngineSet

Holds all engine variants created from a single MDB namespace. Useful when you need both OLTP writes and OLAP reads on the same data.

### SqlTypeConversions

Centralized type conversion utilities. Do not add type handling elsewhere.

| Method | Direction |
|--------|-----------|
| `dateToLong(LocalDate)` | DATE → LONG (epoch days) |
| `longToDate(long)` | LONG → DATE |
| `timestampToLong(Instant)` | TIMESTAMP → LONG (epoch ms) |
| `longToTimestamp(long)` | LONG → TIMESTAMP |
| `timeToLong(LocalTime)` | TIME → LONG (ms since midnight) |
| `longToTime(long)` | LONG → TIME |
| `decimalToBytes(BigDecimal)` | DECIMAL → BYTE_ARRAY |
| `bytesToDecimal(byte[])` | BYTE_ARRAY → DECIMAL |

### MdbSchemaAdapter

Converts MDB `ColumnDescriptor` to PEX `Column` and back. Used by `MdbBackedSchema` when loading table definitions.

### MdbDdlBridge

Intercepts PEX DDL statements (CREATE TABLE, DROP TABLE, ALTER TABLE) and translates them into MDB `SchemaEditor` calls. After creating the MDB table, registers it in `MdbBackedSchema`.

### MdbPredicateTranslator

Translates PEX SQL WHERE predicates into MDB filter expressions for potential pushdown to the column store. (Pushdown wiring is a future enhancement.)

### SqlTransaction

Manages transaction state within a single engine session. Tracks savepoints and coordinates with MDB's transaction support.

---

## Dependencies

```xml
<dependency>
    <groupId>ssg</groupId>
    <artifactId>pex-sql-core</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>ssg</groupId>
    <artifactId>pex-sql-olap</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>ssg</groupId>
    <artifactId>pex-sql-dialects</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>ssg</groupId>
    <artifactId>mdb-api</artifactId>
    <version><!-- MDB version --></version>
</dependency>
```

---

## Distributed SQL

MDB-SQL supports a distributed cluster mode with one MASTER node and one or more REMOTE nodes. The distributed bridge is in the same `ssg.mdb.sql.bridge` package.

### DistributedSqlNode

Encapsulates the coordination layer for a distributed SQL node:
- **MASTER**: starts `MasterCoordinator` + `RemoteNodeAcceptor` on `localNode().port() + 1`. Uses `AutoMaterializingFragmentStore` to write remote-committed deltas into `_live` so SQL reads see them immediately.
- **REMOTE**: connects `MasterChannel` to `masterNode().port() + 1`, performs handshake. Wraps the local store in `TxAwareRemoteFragmentStore` which pushes each DML write to master as an auto-committed delta.

```java
// Start a distributed node and get a ready-to-use database
DistributedEngineResult result = DialectEngineFactory.distributed(
    clusterConfig, basePath, descriptorStore, "public",
    DialectDatabase.DialectType.POSTGRESQL);

try (result) {
    result.db().execute("INSERT INTO orders VALUES (1, 'item', 42.0)");
}
```

### DistributedSqlTransactionManager

Wraps `TransactionManagerImpl` and catches `RemoteCommitException` (conflict or master unreachable), translating it to `MdbException` with a meaningful message including the conflict fragment ID.

### DialectEngineFactory.distributed()

Factory method that calls `DistributedSqlNode.start()` and creates an `MdbDialectDatabase` wired with the distributed store and transaction manager. Returns a `DistributedEngineResult` (node + db pair) that is `AutoCloseable`.

### MdbSqlServerConfig.clusterConfig()

Add a `ClusterConfig` to `MdbSqlServerConfig` to enable distributed mode in `MdbSqlServer`. When non-null, the server starts a `DistributedSqlNode` before accepting connections:

```java
MdbSqlServerConfig config = MdbSqlServerConfig.builder()
    .host("localhost")
    .port(5432)
    .descriptorStore(descriptorStore)
    .basePath(dataDir)
    .defaultNamespace("public")
    .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
    .clusterConfig(DistributedConfig.of(masterDesc, allNodes))
    .build();

try (MdbSqlServer server = MdbSqlServer.start(config)) {
    // server running as MASTER, coordination on port 5433
}
```

See `doc/DISTRIBUTED.md` for full architecture, C++ master integration, and API recommendations.

---

## Conventions

- **Never write directly to MDB** — all mutations must go through `TrackingTable` and `RowStore`
- **SqlTypeConversions is the single source of truth** for type mapping
- **Schema is lazy** — do not assume tables are pre-loaded
- **DialectEngineFactory is the public API** — do not instantiate engine classes directly
