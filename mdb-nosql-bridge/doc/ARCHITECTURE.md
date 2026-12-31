# mdb-nosql-bridge — Architecture

> Part of the [MDB-SQL project](../../doc/ARCHITECTURE.md).

## Purpose

`mdb-nosql-bridge` connects the MDB fragment store to the PEX NoSQL engine
(`pex-nosql-core` + `pex-nosql-dialects`). It provides MDB-backed persistence
for in-memory NoSQL collections and exposes MongoDB and Cassandra dialect
databases backed by durable MDB storage — the NoSQL counterpart of
`mdb-sql-bridge`.

## Components

| Class | Role |
|-------|------|
| `NoSqlDialectFactory` | Public API — creates MongoDB/Cassandra/dialect-neutral MDB-backed NoSQL databases (mirrors `DialectEngineFactory`) |
| `MdbNoSqlDatabase` | Top-level NoSQL DB: in-memory `InMemoryNoSqlDatabase` engine + MDB fragment persistence |
| `TrackingNoSqlCollection` | Wraps `InMemoryCollection`; tracks modified document `_id`s for partial-fragment analysis (mirrors `TrackingTable`) |
| `MdbCollectionSerializer` | Serializes/deserializes `List<Document>` to/from the binary fragment format |
| `SimpleJson` | Minimal JSON parser/serializer with no external dependencies |

## Fragment Layout

Collections persist under the fragment key:

```
snapshot="" / namespace / table="nosql_<collection>" / column="_data" / fragmentId=0
```

`MdbNoSqlDatabase` persistence API:
- `persistCollection(name)` — serialize all documents to MDB
- `loadCollection(name)` — load documents from MDB into the in-memory collection
- `commitAll()` — flush all modified collections

## Collection Binary Format

`MdbCollectionSerializer` format per collection:

```
[4 bytes: doc count]
for each doc:
  [4 bytes: _id length] [_id bytes]
  [4 bytes: json length] [json bytes]
```

The JSON payload is produced/consumed by `SimpleJson` (handles `String`,
`Number`, `Boolean`, `null`, nested objects, arrays).

## Persistence Flow

```mermaid
graph TD
    A[Insert / Update / Delete] --> B[TrackingNoSqlCollection]
    B --> C[delegates to InMemoryCollection — query engine]
    B --> D[tracks modified _ids]
    D --> E[MdbNoSqlDatabase.persistCollection name]
    E --> F[collect all documents via col.find.toList]
    E --> G[serialize via MdbCollectionSerializer.serialize docs]
    E --> H[save fragment to MDB FragmentStore]
```

Loading reverses the process: `loadCollection(name)` fetches the fragment,
deserializes, and repopulates the in-memory collection.

## Partial Fragment Optimization

`TrackingNoSqlCollection` tracks modified document IDs. After DML operations,
`analysePartialFragments()` returns `true` if fewer than 25% of documents were
modified (via `PartialFragmentDecider.preferPartial()`); `clearModifiedTracking()`
resets after a successful `persistCollection()`. The decision is computed but
full serialization is currently used for all persists — writing only the changed
documents as a `.pfrag` partial fragment (the same pattern as `TrackingTable`
in `mdb-sql-bridge`) is the planned enhancement.

## Invariants

- **Never serialize to MDB outside `MdbCollectionSerializer`** — all fragment
  writes go through `MdbNoSqlDatabase.persistCollection()`.
- **`SimpleJson` is the single JSON serializer** — no external JSON libraries.
- **Tracking is per-collection** — each `TrackingNoSqlCollection` tracks its own
  modified IDs independently.
- **`NoSqlDialectFactory` is the public API** — application code does not
  instantiate `MdbNoSqlDatabase` directly.
