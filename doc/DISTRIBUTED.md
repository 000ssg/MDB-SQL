# MDB-SQL Distributed Architecture

This document describes how to run MDB-SQL as a distributed cluster with one master node and one or more remote nodes.

---

## Table of Contents

1. [Architecture Overview](#architecture-overview)
2. [Node Roles](#node-roles)
3. [Commit Protocols](#commit-protocols)
4. [Partial Fragment Delta Push](#partial-fragment-delta-push)
5. [Read Semantics](#read-semantics)
6. [Temporary Namespace](#temporary-namespace)
7. [Using a Java Master](#using-a-java-master)
8. [Using a C++ Master](#using-a-cpp-master)
8. [API Improvement Recommendations](#api-improvement-recommendations)
9. [Limitations Summary](#limitations-summary)

---

## Architecture Overview

```mermaid
graph TD
    subgraph "MASTER node (port P)"
        MS[MdbSqlServer<br/>PostgreSQL wire :P]
        MAF[AutoMaterializingFragmentStore<br/>_live/ on disk]
        MC[MasterCoordinator]
        RNA[RemoteNodeAcceptor<br/>coordination :P+1]
    end

    subgraph "REMOTE node (port R)"
        RS[MdbSqlServer<br/>PostgreSQL wire :R]
        TX[TxAwareRemoteFragmentStore<br/>local replica on disk]
        MCH[MasterChannel<br/>TCP to :P+1]
    end

    Client1["SQL Client"] -->|PG wire| MS
    Client2["SQL Client"] -->|PG wire| RS

    MS --> MAF
    MAF --> MC
    MC --> RNA

    RS --> TX
    TX -->|commitDelta / pushDelta| MCH
    MCH -->|TCP| RNA
    RNA --> MC
    MC -->|materialize into _live| MAF
```

- **Master SQL port** (`P`): accepts PostgreSQL wire protocol connections from SQL clients.
- **Coordination port** (`P+1`): accepts coordination connections from remote nodes (delta pushes, heartbeats).
- **Remote SQL port** (`R`): accepts PostgreSQL wire protocol connections. Reads from local replica. Writes are pushed to master on commit.

---

## Node Roles

### MASTER

- Stores the authoritative copy of all data in `_live/` on disk.
- Accepts `commitDelta` pushes from remote nodes via `RemoteNodeAcceptor` on port+1.
- After each accepted delta, materializes the result into `_live/` so SQL reads see it immediately (`AutoMaterializingFragmentStore`).
- Performs vacuum operations on demand.
- Broadcasts `CMD_SYNC_NOTIFY` to connected remotes after each accepted commit.

### REMOTE

- Maintains a local replica of the data in its own `basePath` directory.
- All DML writes are intercepted by `TxAwareRemoteFragmentStore`: each fragment save is wrapped in a micro-transaction and pushed to master via `MasterChannel` (auto-commit mode), or batched and pushed on explicit `COMMIT`.
- Reads come from the local replica; may lag behind master inserts until `CMD_SYNC_NOTIFY` is processed (see [Read Semantics](#read-semantics)).
- Vacuum operations throw `UnsupportedOperationException` — only master may vacuum.

---

## Commit Protocols

### OPTIMISTIC_DELTA (default)

- Remote writes a tx snapshot locally, then calls `commitDelta` to push the delta to master.
- Master applies the delta and checks for conflicts using fragment-level hash comparison.
- On **no conflict**: master materializes the delta into `_live`, returns `RemoteCommitResult.success(mergedSnapshotName)`.
- On **conflict** (same fragment modified concurrently): master returns `RemoteCommitResult.conflict(fragmentId)`, which is translated to `MdbException` by `DistributedSqlTransactionManager`.

**Trade-offs:**
- Low latency for non-conflicting workloads (single round-trip to master per commit).
- Conflicts require client retry; conflict rate depends on write hot-spots.
- Suitable for workloads where different nodes own different data partitions.

### TWO_PHASE_COMMIT

- Master broadcasts `CMD_PREPARE_TX` to all remotes, waits for acknowledgment, then broadcasts `CMD_COMMIT_PREPARED` or `CMD_ABORT_PREPARED`.
- Provides stronger consistency: either all nodes commit or all abort.
- Higher latency: two network round-trips plus coordination overhead per commit.
- Suitable for workloads requiring cross-node consistency at the cost of throughput.

> **Current MDB-SQL bridge support**: `OPTIMISTIC_DELTA` is fully wired in `DistributedSqlNode`. `TWO_PHASE_COMMIT` is now fully implemented at the MDB layer (`RemoteNodeAcceptor` handles CMD_PREPARE_TX/22, CMD_COMMIT_PREPARED/23, CMD_ABORT_PREPARED/24; `MasterChannel` exposes `prepareTx/commitPrepared/abortPrepared` client methods). Wiring 2PC into `DistributedSqlNode` is the remaining work (see [API Improvement Recommendations](#api-improvement-recommendations)).

---

## Read Semantics

| Node | Read source | Sees master inserts? | Sees own inserts? |
|------|-------------|----------------------|-------------------|
| MASTER | `_live/` (after materialization) | Immediately | Immediately |
| REMOTE | Local replica | Only after `CMD_SYNC_NOTIFY` + sync | Immediately (reads from tx snapshot during tx) |

**Remote read lag**: When the master receives a remote delta push, it sends `CMD_SYNC_NOTIFY` to other connected remotes. The receiving remote's `MasterChannel` processes this notification asynchronously. Until the notification is processed and the local replica is updated, the remote will not see data written by other nodes.

For workloads that require read-your-writes on the master, direct all reads to the master node.

---

<a id="temporary-namespace"></a>
## Temporary Namespace

MDB reserves the namespace `_temp` for session-scoped temporary tables.  Tables in this
namespace are local to each node and are **never pushed to the master** during a commit.

### Semantics

| Property | Behaviour |
|----------|-----------|
| Scope | Single SQL session (connection) |
| Persistence | In-memory only; not pushed to master |
| Cleanup | Automatically removed on COMMIT or ROLLBACK |
| Delta push | Filtered out by `RemoteFragmentStore.commitDelta()` |
| C++ TxManager | `TxManager` skips `_temp` fragments on commit |

### SQL Syntax by Dialect

| Dialect | Syntax |
|---------|--------|
| **PostgreSQL** | `CREATE TEMP TABLE t (...)` or `CREATE TEMPORARY TABLE t (...)` |
| **MySQL** | `CREATE TEMPORARY TABLE t (...)` |
| **Oracle** | `CREATE GLOBAL TEMPORARY TABLE t (...) ON COMMIT DELETE ROWS` |
| **MSSQL** | `CREATE TABLE #t (...)` — the `#` prefix is rewritten to a TEMP table internally |

### FK Constraints

- **Allowed**: `_temp` table references a permanent table (`FOREIGN KEY (col) REFERENCES perm(id)`)
- **Blocked**: Permanent table references a `_temp` table — throws `SQL_ERROR` with message
  `"Foreign key from permanent table '<name>' to temporary table '<ref>' is not allowed"`

### Example (PostgreSQL)

```sql
-- Create a session-scoped staging table
CREATE TEMP TABLE staging (id INTEGER NOT NULL, payload TEXT);
INSERT INTO staging (id, payload) VALUES (1, 'hello');
SELECT * FROM staging;   -- returns 1 row

COMMIT;                  -- staging is automatically dropped
SELECT * FROM staging;   -- error: table not found
```

### Example (MSSQL `#temp` tables)

```sql
CREATE TABLE #work (id INTEGER NOT NULL, status VARCHAR(20));
INSERT INTO work (id, status) VALUES (1, 'pending');
SELECT * FROM work;      -- #work is registered as plain "work"
COMMIT;                  -- work table is cleaned up
```

---

## Using a Java Master

```java
// Find a free port pair (master needs port P and P+1 for coordination)
int masterPort = findFreePortPair(); // e.g. 5432
int remotePort = findFreePort();     // e.g. 5433

// Build node descriptors
NodeDescriptor masterDesc = new NodeDescriptor(
    "master", "localhost", masterPort, NodeRole.MASTER, NodeStatus.STARTING);
NodeDescriptor remoteDesc = new NodeDescriptor(
    "remote-0", "localhost", remotePort, NodeRole.REMOTE, NodeStatus.STARTING);
List<NodeDescriptor> allNodes = List.of(masterDesc, remoteDesc);

// Master config
DistributedConfig masterCfg = DistributedConfig.of(masterDesc, allNodes);
MdbSqlServerConfig masterSrvCfg = MdbSqlServerConfig.builder()
    .host("localhost")
    .port(masterPort)
    .descriptorStore(new FileTableDescriptorStore(masterDataDir))
    .basePath(masterDataDir)
    .defaultNamespace("public")
    .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
    .clusterConfig(masterCfg)
    .build();

try (MdbSqlServer master = MdbSqlServer.start(masterSrvCfg)) {
    // master listening on masterPort; coordination on masterPort+1

    // Remote config
    DistributedConfig remoteCfg = DistributedConfig.of(remoteDesc, allNodes);
    MdbSqlServerConfig remoteSrvCfg = MdbSqlServerConfig.builder()
        .host("localhost")
        .port(remotePort)
        .descriptorStore(new FileTableDescriptorStore(sharedSchemaDir))
        .basePath(remoteDataDir)
        .defaultNamespace("public")
        .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
        .clusterConfig(remoteCfg)
        .build();

    try (MdbSqlServer remote = MdbSqlServer.start(remoteSrvCfg)) {
        // Both nodes running — connect SQL clients to masterPort or remotePort
    }
}
```

If you need direct access to the `DistributedSqlNode` and `MdbDialectDatabase` (e.g., for embedding without a TCP server):

```java
DistributedEngineResult result = DialectEngineFactory.distributed(
    masterCfg, masterDataDir, descriptorStore, "public",
    DialectDatabase.DialectType.POSTGRESQL);

try (result) {
    MdbDialectDatabase db = result.db();
    // Use db.execute(sql) directly
}
```

---

## Using a C++ Master

The MDB distributed protocol is **language-agnostic**: it uses TCP with a framed JSON-over-TCP command layer plus a binary delta payload. A C++ process can act as master for Java remote nodes, provided it implements the same wire protocol.

### Wire Protocol Summary

Commands are defined in `DistributedCommands.java`:

| Constant | ID | Description |
|----------|----|-------------|
| `CMD_PUSH_DELTA` | 20 | Remote sends a delta snapshot to master |
| `CMD_COMMIT_DISTRIBUTED` | 21 | Master responds to a delta push (success or conflict) |
| `CMD_PREPARE_TX` | 22 | Master broadcasts PREPARE phase (2PC) |
| `CMD_COMMIT_PREPARED` | 23 | Master broadcasts COMMIT after successful prepare (2PC) |
| `CMD_ABORT_PREPARED` | 24 | Master broadcasts ABORT after failed prepare (2PC) |
| `CMD_VACUUM_NOTIFY` | 25 | Master notifies remotes of vacuum + fragment remapping |
| `CMD_NODE_READY` | 26 | Remote announces readiness to master |
| `CMD_SYNC_SNAPSHOT` | 27 | Master sends current snapshot name during handshake |
| `CMD_HEARTBEAT` | 28 | Heartbeat ping (either direction) |
| `CMD_SYNC_NOTIFY` | 29 | Master notifies remotes that a peer commit succeeded |

**Framing** (`DistributedProtocol`): each command is a frame: `[4-byte command ID BE] [4-byte JSON length BE] [JSON payload UTF-8]`.

**Delta frames** (`DeltaPushProtocol`): after the `CMD_PUSH_DELTA` header, the binary payload is:
```
[4-byte fragment count BE]
For each fragment:
  [4-byte meta JSON length BE]
  [meta JSON UTF-8: {"snapshot":..., "ns":..., "table":..., "col":..., "id":..., "sfrag":...}]
  [4-byte fragment data length BE]
  [fragment bytes (raw structured payload or plain bytes)]
```

**Handshake sequence**:
1. Remote sends `CMD_NODE_READY` with JSON `{"nodeId": "remote-0"}`.
2. Master responds with `CMD_SYNC_SNAPSHOT` with JSON `{"snapshot": "_live"}`.
3. Remote is now ready to push deltas.

### Benefits of a C++ Master

- **Lower GC pressure**: the master's coordination loop and fragment merging are CPU/memory intensive. A C++ implementation avoids JVM GC pauses.
- **Lower commit latency**: for high-throughput workloads where many remotes push deltas concurrently, a C++ master can process deltas faster.
- **Better suited for coordination role**: the master's job (accept deltas, merge, broadcast) is an I/O-heavy workload well-suited to async C++ (libuv, io_uring, etc.).

### Requirements for C++ Master Implementation

1. **Wire protocol**: Must implement all command IDs listed above with the same framing and JSON field names (`snapshot`, `ns`, `table`, `col`, `id`, `sfrag`, `nodeId`, `targetSnapshot`, `success`, `conflictFragmentId`, `mergedSnapshotName`, `errorMessage`).

2. **Binary delta format**: The fragment bytes must use the same structured payload format (`StructuredPayload.java`): a length-prefixed metadata header followed by raw column data. All field names and byte ordering must match.

3. **Vacuum**: Java remotes throw `UnsupportedOperationException` on VACUUM. The C++ master must implement vacuum on its own schedule and send `CMD_VACUUM_NOTIFY` to remotes with the fragment ID remapping so remotes can update their local indices.

4. **JSON field names**: Exact spelling matters. The Java `DistributedProtocol` helpers use simple string matching (no JSON library). Any deviation in field names will silently break the handshake or commit path.

5. **Monitoring**: The Java implementation uses `StatsRegistry` and `TelemetryReporter` for metrics. A C++ master must expose equivalent metrics (commit count, conflict count, connected remotes) via its own mechanism (Prometheus, StatsD, etc.) since the Java monitoring stack is not used.

---

## API Improvement Recommendations

The following improvements would make the distributed SQL API more ergonomic and production-ready:

1. **`ClusterConfig.fromJson(String json)`** — load cluster topology from a JSON string or file, removing the need to hard-code `NodeDescriptor` constructors in application code.

2. **`DistributedSqlNode.awaitSync(Duration timeout)`** — block until the remote's local replica is known to be in sync with master (i.e., it has processed the latest `CMD_SYNC_NOTIFY`). Essential for read-after-write consistency on remote nodes.

3. **Async sync notification listener** — add a callback API on `MasterChannel` / `DistributedSqlNode` so application code can react to `CMD_SYNC_NOTIFY` events (e.g., invalidate a cache, trigger a refresh query).

4. **`TWO_PHASE_COMMIT` support in the SQL bridge** — `DistributedSqlNode.startRemote` currently uses optimistic delta only; extend to wire up `CMD_PREPARE_TX`/`CMD_COMMIT_PREPARED`/`CMD_ABORT_PREPARED` when `config.commitProtocol() == TWO_PHASE_COMMIT`.

5. **Health check endpoint** — expose an HTTP or PG-wire `SELECT * FROM pg_stat_distributed_nodes` that returns node status, last sync time, lag, and connected remotes.

6. **`DISCOVERY` mode support** — currently only `DIRECT` connection mode is implemented. `DISCOVERY` would allow nodes to find each other via a service registry (e.g., DNS-SD, Consul, etcd) without hard-coded host/port.

7. **Schema replication** — currently both nodes must share the same `TableDescriptorStore` directory (or both have the same schema). Add a protocol for master to push `CREATE TABLE` / `DROP TABLE` notifications to remotes so schema changes auto-propagate.

8. **Conflict retry policy** — add a configurable `ConflictRetryPolicy` interface that the SQL bridge can use to automatically retry conflicting transactions, with backoff.

---

<a id="partial-fragment-delta-push"></a>
## Partial Fragment Delta Push

Starting with commit 9, the distributed delta push path automatically uses **partial fragments** when fewer than 25 % of rows in a fragment were modified during a transaction.

### How it works

1. `TrackingTable` records every modified row ID (via `updateRow` / `removeRow`) in an internal `modifiedRowIds` set.
2. On commit / flush, `TrackingTable.analysePartialFragments()` groups modified row IDs by fragment and calls `PartialFragmentDecider.preferPartial(modifiedRows, totalRows)`.
3. When `preferPartial` returns `true` (ratio < 0.25), `DeltaPushProtocol` serialises the fragment as a `.pfrag` partial fragment (magic `0x47415246_50424D4CL`) containing only the modified rows together with a row-index array.
4. `TxAwareRemoteFragmentStore` wraps each fragment save in a delta push to master. When the partial encoding is selected, only the changed rows are transmitted; the master merges them back into the full `.sfrag` using `FileFragmentStore.mergePartialIntoFull()`.

### Configuration

No configuration is needed.  The 25 % threshold is fixed in `PartialFragmentDecider.PARTIAL_THRESHOLD`.  Partial fragments are automatically preferred for sparse workloads and ignored (full fragment written) for dense ones.

### Performance impact

| Scenario | Delta size vs full | Expected benefit |
|----------|--------------------|-----------------|
| 1 % rows modified | ~1 % of fragment bytes | Large (network + disk I/O) |
| 25 % rows modified | ~25 % of fragment bytes | Moderate |
| > 25 % rows modified | Full fragment | None — full path used |

For typical OLTP workloads where only a handful of rows change per transaction, partial fragments reduce cross-node traffic by up to 99 %, making distributed MDB-SQL practical over slower WAN links.

See `doc/BENCHMARK_RESULTS.md` — [Partial Fragment Benchmarks](#partial-fragment-benchmarks) for measured numbers.

---

## Limitations Summary

| Area | Current limitation |
|------|--------------------|
| Remote reads | Remote SELECT reads from local replica; may lag behind master inserts |
| Schema sharing | Both nodes must point to the same `TableDescriptorStore` directory (or have identical schemas) |
| Vacuum | Only master can vacuum; `VACUUM` on remote raises SQL error |
| TWO_PHASE_COMMIT | MDB layer fully implemented (CMD 22/23/24); SQL bridge wiring in `DistributedSqlNode` is pending |
| DISCOVERY mode | Only `DIRECT` connection supported; no service-discovery integration |
| Read-your-writes on remote | After remote INSERT, remote SELECT may not see the data until sync notification |
| Conflict handling | No automatic retry; client must retry on conflict `MdbException` |
| Monitoring | Java `TelemetryReporter`; C++ master requires separate metrics implementation |
| DDL propagation | CREATE TABLE must be issued on master; remote sees it via shared schema store |
