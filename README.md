![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Maven 3.9+](https://img.shields.io/badge/Maven-3.9%2B-C71A36?logo=apachemaven)
![Gradle 9.6+](https://img.shields.io/badge/Gradle-9.6%2B-02303A?logo=gradle)
![Tests 504](https://img.shields.io/badge/tests-504-brightgreen)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)

# MDB-SQL

MDB-SQL is a multi-module Java project that bridges **MDB** (a columnar Java/C++ database engine) with **PEX-SQL** (an in-memory SQL engine with dialects and OLAP support). It enables **PostgreSQL wire-protocol SQL access** to MDB-backed data, with support for OLTP, OLAP, streaming, and multi-dialect SQL. Both **Maven** and **Gradle** build systems are supported.

> **Architecture and design details**: [doc/ARCHITECTURE.md](doc/ARCHITECTURE.md)

---

<a id="table-of-contents"></a>
## Table of Contents

- [Features](#features)
- [Architecture](#architecture)
- [Module Layout](#module-layout)
- [Quick Start](#quick-start)
- [Usage](#usage)
  - [Core Engine (OLTP)](#core-engine)
  - [OLAP Engine](#olap-engine)
  - [Multi-Dialect Engine](#multi-dialect-engine)
  - [Mixed Engine Set](#mixed-engine-set)
  - [PostgreSQL Wire Server](#postgresql-wire-server)
  - [Networking Architecture](#networking-architecture)
  - [Distributed SQL](#distributed-sql-usage)
  - [NoSQL Support](#nosql-support)
- [Type Mappings](#type-mappings)
- [Configuration Reference](#configuration-reference)
- [Building and Running](#building-and-running)
- [Testing](#testing)
- [Project Structure](#project-structure)
- [Roadmap](#roadmap)
- [Release Procedure](#release-procedure)
- [Authors](#authors)

---

<a id="features"></a>
## Features

### Bridge (mdb-sql-bridge)

- **TrackingTable** — PEX `Table` subclass that mirrors every DML mutation (addRow, removeRow, updateRow) to MDB via `RowStore`; includes a lazy hash-index on NOT NULL columns for O(1) equi-predicate lookup via `lookupByIndex()`; tracks modified row IDs per transaction and exposes `analysePartialFragments()` / `modifiedRowIds()` / `clearModifiedTracking()` for sparse-update optimisation using `PartialFragmentDecider` (< 25 % threshold)
- **MdbBackedSchema** — PEX `Schema` backed by MDB namespace; lazy-loads table definitions from MDB `TableDescriptor` on first access
- **MdbSqlDatabase** — PEX `InMemoryDatabase` subclass with MDB-backed schema; exposes `executeBatch(String, Stream<Object[]>)` and `executeBatch(String, List<Object[]>)` for parse-once batch inserts, and `tryOnConflictDoNothingEarlyOut()` for O(1) conflict detection
- **MdbDialectDatabase** — combines `MdbSqlDatabase` with PEX `DialectDatabase`; supports Oracle, MySQL, MSSQL, PostgreSQL dialects; intercepts `INSERT ... ON CONFLICT (cols) DO NOTHING` for hash-index early-out
- **OlapMdbDatabase** — combines `MdbSqlDatabase` with PEX `OlapDatabase`; adds window functions, CTEs, ROLLUP/CUBE
- **StreamingMdbDatabase** — combines `MdbSqlDatabase` with PEX `StreamSimulator`; adds tumbling/hopping/sliding/session windows
- **DialectEngineFactory** — single entry point to create any engine variant (core, oltp, olap, streaming, mixed, distributed) sharing one MDB namespace
- **MdbEngineSet** — holder for all engine types sharing one storage layer
- **SqlTypeConversions** — centralized DATE/TIMESTAMP/TIME ↔ LONG, DECIMAL/BLOB ↔ BYTE_ARRAY conversions
- **MdbSchemaAdapter** — converts MDB column descriptors to PEX column definitions and back; preserves `ColumnDescriptor.defaultValue` through the full roundtrip
- **DistributedSqlNode** — manages coordination layer for distributed nodes (MASTER starts acceptor on port+1; REMOTE connects and pushes deltas)
- **DistributedSqlTransactionManager** — wraps TransactionManagerImpl; translates `RemoteCommitException` → `MdbException` for the SQL layer
- **TxAwareRemoteFragmentStore** — remote-side store that intercepts saves and pushes deltas to master (auto-commit mode and explicit tx mode)
- **AutoMaterializingFragmentStore** — master-side store that materializes each committed delta into `_live` so SQL reads see remote data immediately
- **MdbDdlBridge** — intercepts PEX DDL (CREATE TABLE, DROP TABLE) and translates to MDB `SchemaEditor` calls
- **MdbPredicateTranslator** — translates PEX SQL WHERE predicates into MDB filter expressions for pushdown

### Server (mdb-sql-server-impl)

- **PostgreSQL wire protocol v3** (simple query + extended query); extended-query pipeline (multiple Bind+Execute before Sync) flushed as a single `executeBatch` call at Sync
- Trust authentication (no password required)
- **`NetworkTransport` abstraction** — pluggable networking layer
- **`BlockingTransport`** — default; `ServerSocketChannel` blocking + virtual threads
- **`LegoFlowTransport`** — lego-flow `ServiceContext` integration + virtual threads
- **`SocketDataChannel`** — lego-flow `DataChannel` adapter over blocking `SocketChannel`
- **`ConnectionHandler`** — functional interface called once per accepted connection
- Per-connection session handler (`PgWireSession`) now accepts `DataChannel`
- MDB `ColumnType` → PostgreSQL OID mapping (`PgTypeMapper`)
- Configurable via `MdbSqlServerConfig` with builder pattern

---

<a id="architecture"></a>
## Architecture

### System Overview

```mermaid
flowchart TD
    Client[PostgreSQL Client<br/>psql / JDBC / pgAdmin] -->|PG Wire v3| Server[MdbSqlServer<br/>TCP Listener]
    Server --> Session[PgWireSession<br/>per connection]
    Session -->|SQL text| Engine[DialectEngineFactory<br/>creates engine variants]
    Engine --> Core[MdbSqlDatabase<br/>OLTP]
    Engine --> Olap[OlapMdbDatabase<br/>Window Functions / CTEs]
    Engine --> Dialect[MdbDialectDatabase<br/>Oracle / MySQL / PostgreSQL]
    Engine --> Stream[StreamingMdbDatabase<br/>Tumbling / Hopping Windows]
    Core --> Schema[MdbBackedSchema<br/>Lazy-loaded from MDB]
    Schema --> Table[TrackingTable<br/>Mirrors DML to MDB]
    Table -->|RowStore| MDB[(MDB Column Store<br/>Fragments + TableDescriptor)]
```

### Module Dependencies

```mermaid
flowchart BT
    BRIDGE[mdb-sql-bridge<br/>TrackingTable · Schema · Factory]
    SERVER[mdb-sql-server-impl<br/>PG Wire v3 · Session · Config]
    INTEGRATION[mdb-sql-integration<br/>Integration Tests]
    PEXSQL[ssg:pex-sql-core<br/>InMemoryDatabase · Schema · Table]
    PEXOLAP[ssg:pex-sql-olap<br/>OlapDatabase · Window Functions]
    PEXDIALECTS[ssg:pex-sql-dialects<br/>DialectDatabase]
    MDB[ssg:mdb-api<br/>ColumnStore · RowStore · TableDescriptor]

    BRIDGE --> PEXSQL
    BRIDGE --> PEXOLAP
    BRIDGE --> PEXDIALECTS
    BRIDGE --> MDB
    SERVER --> BRIDGE
    INTEGRATION --> BRIDGE
    INTEGRATION --> SERVER
```

### DML Mutation Flow

```mermaid
sequenceDiagram
    participant Client as SQL Client
    participant PEX as PEX SQL Engine
    participant TT as TrackingTable
    participant RS as MDB RowStore
    participant FS as MDB FragmentStore

    Client->>PEX: INSERT INTO t VALUES (1, 'Alice')
    PEX->>TT: addRow(row)
    TT->>TT: add to in-memory PEX table
    TT->>RS: addRow(fragmentId, values)
    RS->>FS: persist to column store
    TT-->>PEX: rowId
    PEX-->>Client: ok (1 row affected)
```

### Type Mapping

```mermaid
flowchart LR
    SQL_DATE[SQL DATE] -->|epoch days| LONG[MDB LONG]
    SQL_TS[SQL TIMESTAMP] -->|epoch ms| LONG
    SQL_TIME[SQL TIME] -->|ms since midnight| LONG
    SQL_DEC[SQL DECIMAL] -->|serialized| BYTE_ARRAY[MDB BYTE_ARRAY]
    SQL_BLOB[SQL BLOB] --> BYTE_ARRAY
    SQL_INT[SQL INTEGER] --> INT[MDB INT]
    SQL_LONG[SQL BIGINT] --> LONG2[MDB LONG]
    SQL_FLOAT[SQL FLOAT] --> FLOAT[MDB FLOAT]
    SQL_DOUBLE[SQL DOUBLE] --> DOUBLE[MDB DOUBLE]
    SQL_STR[SQL VARCHAR] --> STRING[MDB STRING]
    SQL_BOOL[SQL BOOLEAN] --> BOOL[MDB BOOLEAN]
```

---

<a id="module-layout"></a>
## Module Layout

| Module | Artifact | Description |
|--------|----------|-------------|
| **mdb-sql-bridge** | `ssg:mdb-sql-project-bridge` | Core bridge: TrackingTable, MdbBackedSchema, engine factory, type conversions, DDL bridge |
| **mdb-sql-server-impl** | `ssg:mdb-sql-project-server` | PostgreSQL wire protocol v3 TCP server, per-connection session handler, type mapper |
| **mdb-sql-integration** | `ssg:mdb-sql-project-integration` | Integration tests: DDL/DML, SELECT, OLAP, multi-dialect |
| **mdb-sql-benchmarks** | (not published) | JFR-based benchmarks: engine variants, dialect comparison, query complexity ladder |
| **mdb-nosql-bridge** | `ssg:mdb-nosql-project-bridge` | MDB-backed NoSQL engine: TrackingNoSqlCollection, MdbNoSqlDatabase, MdbCollectionSerializer, SimpleJson serializer |
| **mdb-nosql-integration** | `ssg:mdb-nosql-project-integration` | NoSQL integration tests: MongoDB, Cassandra, persistence, compliance |
| **mdb-sql-demos** | (not published) | Usage examples and scenario demonstrations (`DemoRunner`) |
| **mdb-sql-interop-tests** | (not published) | Opt-in interop cells: PEX ↔ MDB ↔ MDB-SQL pipeline, per-dialect SQL, OLAP/mixed (run-interop CI job) |

---

<a id="quick-start"></a>
## Quick Start

### Maven

```xml
<!-- Core bridge only -->
<dependency>
    <groupId>ssg</groupId>
    <artifactId>mdb-sql-project-bridge</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>

<!-- Add the wire server if you need PostgreSQL wire protocol access -->
<dependency>
    <groupId>ssg</groupId>
    <artifactId>mdb-sql-project-server</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
```

### Gradle

```kotlin
repositories {
    mavenLocal()   // required — ssg artifacts are not published to Maven Central
    mavenCentral()
}

dependencies {
    // Core bridge only
    implementation("ssg:mdb-sql-project-bridge:0.2.0-SNAPSHOT")

    // Add the wire server if you need PostgreSQL wire protocol access
    implementation("ssg:mdb-sql-project-server:0.2.0-SNAPSHOT")
}
```

> **Note:** Java 25 is required. MDB and PEX artifacts must be installed to the local Maven repository first (`mvn install` in the MDB and PEX projects).

---

<a id="usage"></a>
## Usage

<a id="core-engine"></a>
### Core Engine (OLTP)

Create an OLTP engine backed by MDB and execute SQL:

```java
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Files;

// Obtain MDB storage components (a temp dir is enough to get started)
var store = new InMemoryFragmentStore();
var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-"));
var basePath = Files.createTempDirectory("mdb-data-");

// Create an OLTP engine (standard SQL with MDB storage, PostgreSQL dialect)
try (var db = DialectEngineFactory.oltp(
        store, descriptors, null, basePath, "public",
        DialectDatabase.DialectType.POSTGRESQL)) {
    // DDL
    db.execute("CREATE TABLE employees (id INTEGER, name VARCHAR(100), dept VARCHAR(50))");

    // DML
    db.execute("INSERT INTO employees VALUES (1, 'Alice', 'Engineering')");
    db.execute("INSERT INTO employees VALUES (2, 'Bob', 'Marketing')");

    // Query
    var result = db.execute("SELECT name, dept FROM employees WHERE dept = 'Engineering'");
}
```

<a id="olap-engine"></a>
### OLAP Engine

Use the OLAP engine for window functions, CTEs, and multi-dimensional aggregation:

```java
// Same `store` / `descriptors` / `basePath` as above
try (var db = DialectEngineFactory.olap(store, descriptors, null, basePath, "olap_ns")) {
    db.execute("CREATE TABLE sales (id INT, region VARCHAR(20), amount INT)");
    db.execute("INSERT INTO sales VALUES (1, 'East', 100)");
    db.execute("INSERT INTO sales VALUES (2, 'East', 200)");
    db.execute("INSERT INTO sales VALUES (3, 'West', 150)");

    // Window function: running total per region
    var result = db.execute("""
        SELECT id, region, amount,
               SUM(amount) OVER (PARTITION BY region ORDER BY id) AS running_total
        FROM sales
        """);

    // CTE query
    var cteResult = db.execute("""
        WITH regional_totals AS (
            SELECT region, SUM(amount) AS total
            FROM sales
            GROUP BY region
        )
        SELECT * FROM regional_totals ORDER BY total DESC
        """);

    // ROLLUP for subtotals
    var rollupResult = db.execute("""
        SELECT region, SUM(amount)
        FROM sales
        GROUP BY ROLLUP(region)
        """);
}
```

<a id="multi-dialect-engine"></a>
### Multi-Dialect Engine

Access Oracle, MySQL, or PostgreSQL dialect features:

```java
import ssg.pex.sql.dialects.DialectDatabase.DialectType;

// Same `store` / `descriptors` / `basePath` as above — one engine per dialect
try (var db = DialectEngineFactory.oltp(store, descriptors, null, basePath, "pg_ns", DialectType.POSTGRESQL)) {
    db.execute("CREATE TABLE products (id INT, name VARCHAR(100), price DOUBLE)");
    db.execute("INSERT INTO products VALUES (1, 'Widget', 9.99)");

    // PostgreSQL-specific: ON CONFLICT upsert
    db.execute("""
        INSERT INTO products VALUES (1, 'Widget', 12.99)
        ON CONFLICT (id) DO UPDATE SET price = 12.99
        """);

    // PostgreSQL-specific: type cast and ILIKE
    db.execute("SELECT name, price::INT FROM products WHERE name ILIKE '%widget%'");
}

try (var db = DialectEngineFactory.oltp(store, descriptors, null, basePath, "oracle_ns", DialectType.ORACLE)) {
    db.execute("CREATE TABLE emp (id INT, name VARCHAR(50), mgr_id INT)");
    // Oracle CONNECT BY hierarchical query
    db.execute("SELECT * FROM emp CONNECT BY PRIOR id = mgr_id START WITH mgr_id IS NULL");
}
```

<a id="mixed-engine-set"></a>
### Mixed Engine Set

Get all engine types sharing one MDB namespace:

```java
import ssg.mdb.sql.bridge.MdbEngineSet;
import ssg.pex.sql.dialects.DialectDatabase.DialectType;

// All three flavours share one store over separate namespaces
MdbEngineSet engines = DialectEngineFactory.mixed(
        store, descriptors, null, basePath,
        "oltp_ns", "olap_ns", "stream_ns",
        DialectType.POSTGRESQL);

// Use OLTP for writes
try (var oltp = engines.oltp()) {
    oltp.execute("CREATE TABLE orders (id INT, status VARCHAR(20), amount DOUBLE)");
    oltp.execute("INSERT INTO orders VALUES (1, 'NEW', 99.99)");
}

// Use OLAP for analytics on the same data
try (var olap = engines.olap()) {
    var result = olap.execute("""
        SELECT status, SUM(amount) AS total,
               RANK() OVER (ORDER BY SUM(amount) DESC) AS rank
        FROM orders
        GROUP BY status
        """);
}
```

<a id="postgresql-wire-server"></a>
### PostgreSQL Wire Server

Start an MDB-backed PostgreSQL wire protocol server:

```java
import ssg.mdb.sql.server.MdbSqlServer;
import ssg.mdb.sql.server.MdbSqlServerConfig;

MdbSqlServerConfig config = MdbSqlServerConfig.builder()
    .host("localhost")
    .port(5432)
    .fragmentStore(fragmentStore)
    .descriptorStore(descriptorStore)
    .txManager(null)
    .basePath(basePath)
    .defaultNamespace("public")
    .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
    .build();

// Default (BlockingTransport — ServerSocketChannel + virtual threads):
try (MdbSqlServer server = MdbSqlServer.start(config)) {
    // psql -h localhost -p 5432 -U test
}

// With lego-flow transport:
try (MdbSqlServer server = MdbSqlServer.start(config, new LegoFlowTransport("localhost", 5432))) {
    // lego-flow ServiceContext lifecycle integration
}
```

#### Networking Architecture

The server's networking layer is abstracted behind `NetworkTransport`:

```mermaid
flowchart LR
    MdbSqlServer -->|"start(config, transport)"| NetworkTransport
    NetworkTransport -->|"start(ConnectionHandler)"| AcceptLoop[Accept Loop<br/>virtual thread]
    AcceptLoop -->|"DataChannel per connection"| PgWireSession
```

| Transport | Description |
|-----------|-------------|
| `BlockingTransport` | Default; `ServerSocketChannel` blocking + virtual threads |
| `LegoFlowTransport` | lego-flow `ServiceContext` + `ProcessorStatistics` integration |
| Custom `NetworkTransport` | Implement the interface for TLS, QUIC, or any other transport |

<a id="distributed-sql-usage"></a>
### Distributed SQL

Run MDB-SQL as a multi-node cluster with one MASTER and one or more REMOTEs. Each node serves SQL on its own port. REMOTE writes are pushed to master synchronously on commit via `TxAwareRemoteFragmentStore`. The master materializes each committed delta into `_live` so subsequent SELECT queries see the data immediately.

```java
// Topology
NodeDescriptor masterDesc = new NodeDescriptor("master", "localhost", 5432, NodeRole.MASTER, NodeStatus.STARTING);
NodeDescriptor remoteDesc = new NodeDescriptor("remote-0", "localhost", 5433, NodeRole.REMOTE, NodeStatus.STARTING);
List<NodeDescriptor> allNodes = List.of(masterDesc, remoteDesc);

// Both nodes share the same schema directory (or use identical schemas)
TableDescriptorStore sharedSchema = new FileTableDescriptorStore(schemaDir);

// Start MASTER (coordination on port 5433)
MdbSqlServerConfig masterCfg = MdbSqlServerConfig.builder()
    .host("localhost").port(5432)
    .descriptorStore(sharedSchema).basePath(masterDataDir)
    .defaultNamespace("public")
    .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
    .clusterConfig(DistributedConfig.of(masterDesc, allNodes))
    .build();
try (MdbSqlServer master = MdbSqlServer.start(masterCfg)) {
    // Start REMOTE (connects to master:5433)
    MdbSqlServerConfig remoteCfg = MdbSqlServerConfig.builder()
        .host("localhost").port(5434)
        .descriptorStore(sharedSchema).basePath(remoteDataDir)
        .defaultNamespace("public")
        .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
        .clusterConfig(DistributedConfig.of(remoteDesc, allNodes))
        .build();
    try (MdbSqlServer remote = MdbSqlServer.start(remoteCfg)) {
        // SQL clients connect to :5432 (master) or :5434 (remote)
        // INSERT on remote is pushed to master; SELECT on master sees it
    }
}
```

See [`doc/DISTRIBUTED.md`](doc/DISTRIBUTED.md) for full architecture documentation, C++ master integration, and API recommendations.

---

<a id="type-mappings"></a>
## Type Mappings

`SqlTypeConversions` is the single source of truth for SQL ↔ MDB type translation:

| SQL Type | MDB Type | Conversion |
|----------|----------|------------|
| INTEGER | INT | direct |
| BIGINT | LONG | direct |
| FLOAT | FLOAT | direct |
| DOUBLE | DOUBLE | direct |
| VARCHAR / TEXT | STRING | direct |
| BOOLEAN | BOOLEAN | direct |
| DATE | LONG | epoch days |
| TIMESTAMP | LONG | epoch milliseconds |
| TIME | LONG | milliseconds since midnight |
| DECIMAL / NUMERIC | BYTE_ARRAY | serialized BigDecimal bytes |
| BLOB / BINARY | BYTE_ARRAY | raw bytes |

---

<a id="configuration-reference"></a>
## Configuration Reference

`MdbSqlServerConfig` is built using a fluent builder:

| Field | Type | Default | Description |
|-------|------|---------|-------------|
| `host` | `String` | `"localhost"` | TCP bind address |
| `port` | `int` | `5432` | TCP listen port |
| `defaultDialect` | `DialectDatabase.DialectType` | `POSTGRESQL` | SQL dialect applied to client sessions |
| `olapEnabled` | `boolean` | `false` | Enable OLAP (window functions, CTEs) on the wire |
| `streamingEnabled` | `boolean` | `false` | Enable the streaming engine |
| `defaultNamespace` | `String` | `"public"` | MDB namespace to serve |
| `fragmentStore` | `FragmentStore` | required | MDB fragment storage |
| `descriptorStore` | `TableDescriptorStore` | required | MDB `TableDescriptor` persistence |
| `txManager` | `TransactionManager` | `null` | MDB transaction manager |
| `basePath` | `Path` | required | Filesystem base path for the schema view |
| `clusterConfig` | `ClusterConfig` | `null` (standalone) | Cluster topology for distributed mode |

```java
MdbSqlServerConfig config = MdbSqlServerConfig.builder()
    .host("0.0.0.0")
    .port(15432)
    .olapEnabled(true)
    .fragmentStore(store)
    .descriptorStore(descriptors)
    .basePath(basePath)
    .build();
```

---

<a id="building-and-running"></a>
## Building and Running

### Prerequisites

- **JDK 25**
- **Maven 3.9+** or **Gradle 8.14+** (Gradle wrapper included — no separate install needed)
- MDB and PEX artifacts installed in local Maven repository (`mvn install` in those projects first)

### Maven

```bash
# Full build with tests
mvn clean verify

# Skip tests
mvn clean package -DskipTests

# Run integration tests only
mvn test -pl mdb-sql-integration

# Run bridge unit tests
mvn test -pl mdb-sql-bridge
```

### Gradle

```bash
# Full build with tests
./gradlew build

# Skip tests
./gradlew build -x test

# Compile only (all modules)
./gradlew classes

# Run all tests
./gradlew test

# Run a specific module's tests
./gradlew :mdb-sql-integration:test
./gradlew :mdb-sql-bridge:test

# Run benchmarks
./gradlew :mdb-sql-benchmarks:test

# List all tasks
./gradlew tasks
```

---

<a id="nosql-support"></a>
## NoSQL Support

MDB-SQL now supports MongoDB and Cassandra dialect NoSQL databases backed by MDB
fragment storage. The `mdb-nosql-bridge` module wraps PEX NoSQL with MDB persistence;
`mdb-nosql-integration` provides 118 integration tests.

See [`doc/NOSQL_COMPLIANCE.md`](doc/NOSQL_COMPLIANCE.md) for the full feature support matrix.

### MongoDB via MDB

```java
import ssg.mdb.nosql.bridge.NoSqlDialectFactory;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.mongodb.MongoQuery;
import ssg.pex.nosql.dialects.mongodb.MongoUpdate;

var factory = new NoSqlDialectFactory(fragmentStore, "public");
var mongo   = factory.createMongoDb();
var orders  = mongo.getMongoCollection("orders");

// Insert
orders.insertOne(Document.of("orderId", 1, "status", "NEW", "amount", 99.99));
orders.insertMany(List.of(
    Document.of("orderId", 2, "status", "NEW",  "amount", 45.00),
    Document.of("orderId", 3, "status", "DONE", "amount", 120.00)
));

// Query
var pending = orders.find(MongoQuery.eq("status", "NEW")).toList();
var large   = orders.find(MongoQuery.gt("amount", 50.0)).toList();

// Update
orders.updateMany(MongoQuery.eq("status", "NEW"), MongoUpdate.set("status", "PROCESSING"));

// Persist to MDB
var mdbDb = factory.createDatabase(NoSqlDialect.MONGODB);
// ... insert via mdbDb.getCollection("orders") ...
mdbDb.commitAll();       // flush to MDB fragments
mdbDb.loadCollection("orders");  // reload from MDB on next startup
```

### Cassandra via MDB

```java
var factory = new NoSqlDialectFactory(fragmentStore, "public");
var cass    = factory.createCassandra();
var session = cass.connect("inventory");

session.execute("CREATE TABLE items (id INT PRIMARY KEY, name TEXT, qty INT)");
session.execute("INSERT INTO items (id, name, qty) VALUES (1, 'Widget', 100)");
var rs = session.execute("SELECT * FROM items WHERE qty > 50 ALLOW FILTERING");
```

### Gradle

```kotlin
dependencies {
    implementation("ssg:mdb-nosql-project-bridge:0.2.0-SNAPSHOT")
    testImplementation("ssg:mdb-nosql-project-integration:0.2.0-SNAPSHOT")
}
```

---

<a id="testing"></a>
## Testing

| Module | Tests | Focus |
|--------|------:|-------|
| mdb-sql-bridge | 129 | TrackingTable, type conversions, schema adapter, transactions, engine factory, interop smoke, distributed cluster, predicate push-down, DDL bridge |
| mdb-sql-server-impl | 55 | PG wire type mapping, wire protocol (scripted channel + real socket), transport + server lifecycle |
| mdb-nosql-bridge | 36 | SimpleJson, fragment byte layout, modified-`_id` tracking, dialect factory (Mongo + Cassandra) |
| mdb-sql-integration | 50 | DDL/DML, SELECT, OLAP, multi-dialect, partial fragments, network, PG wire |
| mdb-sql-integration (distributed) | 7 | Master/remote cluster, delta propagation, VACUUM, roles |
| mdb-sql-integration (temp namespace) | 10 | CREATE TEMP TABLE, cleanup, FK guard, dialect variants |
| mdb-sql-integration (dialect compliance) | 83 | Full dialect matrix: DDL (24), DML (24), FK (8), OLAP (16), Upsert (5), dialect differences (6) |
| mdb-sql-benchmarks | 17 | Engine variants, dialect comparison, temp table throughput, partial fragments |
| mdb-nosql-integration | 26 | MongoDB CRUD, query operators, update operators, aggregation pipeline, persistence |
| mdb-nosql-integration (Cassandra) | 20 | DDL, DML, SELECT WHERE, prepared statements, batch CQL, persistence |
| mdb-nosql-integration (compliance) | 46 | Cross-dialect: MongoDb (15), Cassandra (14), DialectDifferences (17) |
| mdb-nosql-integration (persistence) | 17 | SimpleJson, serializer, tracking IDs, commitAll, reload |
| mdb-nosql-integration (benchmark) | 9 | 10k insert, filter query, aggregation, commitAll timing |
| **Total** | **504** | |

Testing stack: **JUnit 5**, **AssertJ**.

All integration tests use `InMemoryFragmentStore` for volatile MDB storage — no disk setup required.

---

<a id="project-structure"></a>
## Project Structure

```
MDB-SQL/
  pom.xml                      Maven root (8 modules)
  build.gradle.kts             Gradle root (8 modules)
  settings.gradle.kts          Gradle module declarations
  gradle.properties            version pins (siblings, JUnit, AssertJ, SLF4J)
  gradlew                      Gradle wrapper
  AGENTS.md / CLAUDE.md        development guide (symlink)
  PROGRESS.md                  live effort status (unify_0_2_0)
  doc/
    ARCHITECTURE.md            project architecture (module split + design decisions)
    COMPLIANCE.md              SQL dialect compliance matrix + pinned spec references
    NOSQL_COMPLIANCE.md        NoSQL dialect compliance matrix
    DISTRIBUTED.md             distributed architecture guide
    BENCHMARK_RESULTS.md       benchmark measurements and analysis
    RELEASE_PROCEDURE.md       release procedure
    REQUIREMENTS.md            append-only requirements history
    DOCUMENTATION_PRINCIPLES.md  documentation tiering/ownership rule set
    plans/                     effort plans + WIP ledgers
  <module>/                    every leaf module:
    README.md                  overview + badges (Tests badge = count home)
    AGENTS.md / CLAUDE.md      module notes (symlink)
    pom.xml / build.gradle.kts dual-reactor build (demos: Gradle only)
    doc/ARCHITECTURE.md        module architecture
    doc/REQUIREMENTS.md        append-only module history
    src/
```

The per-module class maps live in each module's `doc/ARCHITECTURE.md`.

---

<a id="release-procedure"></a>
## Release Procedure

For the complete step-by-step release guide, see [doc/RELEASE_PROCEDURE.md](doc/RELEASE_PROCEDURE.md).

---

<a id="roadmap"></a>
## Roadmap

| Area | Feature | Status |
|------|---------|--------|
| **Bridge** | MDB predicate pushdown via `MdbPredicateTranslator` | Planned |
| **Server** | Connection pooling in `MdbSqlServer` | Planned |
| **Server** | TLS support in the wire protocol server | Planned |
| **Server** | COPY protocol for bulk data loading | Planned |
| **Server** | Prepared statement caching per connection | Planned |
| **Operations** | Metrics / telemetry endpoint | Planned |
| **Client** | Native JDBC driver using PG wire protocol | Planned |
| **Distributed** | `TWO_PHASE_COMMIT` wiring in `DistributedSqlNode` | Planned |
| **Distributed** | `DISCOVERY` mode (service discovery) | Planned |
| **Distributed** | Automatic schema replication to remotes | Planned |
| **Distributed** | Conflict retry policy with backoff | Planned |
| **Distributed** | `DistributedSqlNode.awaitSync()` for read-your-writes | Planned |

---

<a id="authors"></a>
## Authors

- **Sergey Sidorov** — architecture, implementation, and tests
