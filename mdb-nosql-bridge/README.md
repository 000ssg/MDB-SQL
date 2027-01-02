# mdb-nosql-bridge

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 36](https://img.shields.io/badge/tests-36-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

Bridge module connecting the MDB fragment store to the PEX NoSQL engine (`pex-nosql-core` +
`pex-nosql-dialects`). Provides MDB-backed persistence for in-memory NoSQL collections and
exposes MongoDB and Cassandra dialect databases backed by durable MDB storage.

> **Architecture and design details**: see `doc/ARCHITECTURE.md` at the project root.

---

## Purpose

This module implements the bridge between two independent systems:

- **MDB** — a columnar Java/C++ database engine with fragments, row stores, and JSON-backed schema descriptors
- **PEX NoSQL** — an in-memory NoSQL engine supporting MongoDB-style and CQL/Cassandra query styles

The bridge enables NoSQL operations to read from and write to MDB fragment storage while using
PEX NoSQL as the query-side engine.

---

## Key Classes

### NoSqlDialectFactory

The single entry point for creating MDB-backed NoSQL databases.

```java
var factory = new NoSqlDialectFactory(fragmentStore, "public");

// MongoDB-flavored database (backed by MDB)
MongoDbDatabase mongo = factory.createMongoDb();

// Cassandra-flavored database (backed by MDB)
CassandraDatabase cassandra = factory.createCassandra();

// Raw MDB NoSQL database (dialect-neutral)
MdbNoSqlDatabase db = factory.createDatabase(NoSqlDialect.MONGODB);
```

### MdbNoSqlDatabase

Top-level NoSQL database backed by an MDB `FragmentStore`. Uses an
`InMemoryNoSqlDatabase` as the query engine and persists documents to MDB
fragments using a custom binary format.

- **Fragment key**: `snapshot="" / namespace / table="nosql_<collection>" / column="_data" / fragmentId=0`
- **Lazy collections**: `getCollection(name)` wraps the in-memory collection in a `TrackingNoSqlCollection`
- **Persistence**: `persistCollection(name)` — serialize all docs to MDB; `loadCollection(name)` — load docs from MDB; `commitAll()` — flush all modified collections
- **Dialect wrappers**: `asMongoDb()` returns a `MongoDbDatabase` using the in-memory engine; `asCassandra()` returns a `CassandraDatabase` using the same engine

### TrackingNoSqlCollection

Wraps an `InMemoryCollection` and tracks which document `_id`s have been inserted,
updated, or deleted since the last `clearModifiedTracking()`. This tracking is used
by the partial-fragment decision logic.

- `modifiedIds()` — set of modified document IDs since last flush
- `analysePartialFragments()` — returns `true` if fewer than 25% of documents were modified (via `PartialFragmentDecider.preferPartial()`)
- `clearModifiedTracking()` — reset after a successful `persistCollection()` call

### MdbCollectionSerializer

Serializes and deserializes a `List<Document>` to/from a compact binary format.
Uses `SimpleJson` for the JSON payload within each document entry.

Binary format per collection:
```
[4 bytes: doc count]
for each doc:
  [4 bytes: _id length] [_id bytes]
  [4 bytes: json length] [json bytes]
```

### SimpleJson

Minimal JSON parser and serializer with no external dependencies. Handles
`String`, `Number`, `Boolean`, `null`, nested objects, and arrays.
Used exclusively by `MdbCollectionSerializer` — do not add JSON handling elsewhere.

---

## How Persistence Works

```
Insert / Update / Delete
        │
        ▼
TrackingNoSqlCollection
  ├── delegates to InMemoryCollection (query engine)
  └── tracks modified _ids
        │
        ▼
MdbNoSqlDatabase.persistCollection(name)
  ├── collect all documents via col.find().toList()
  ├── serialize via MdbCollectionSerializer.serialize(docs)
  └── save Fragment to MDB FragmentStore
        │
        ▼
  Fragment key: "" / namespace / nosql_<name> / _data / 0
```

Loading reverses the process: `loadCollection(name)` fetches the fragment,
deserializes, and repopulates the in-memory collection.

---

## Partial Fragment Optimization

`TrackingNoSqlCollection` tracks modified document IDs. After DML operations:

```java
MdbNoSqlDatabase db = factory.createDatabase(NoSqlDialect.MONGODB);
var col = (TrackingNoSqlCollection) db.getCollection("orders");

// ... insert/update/delete operations ...

boolean preferPartial = col.analysePartialFragments();
// preferPartial == true if < 25% of total docs were modified
```

If `preferPartial` is `true`, a future enhancement can write only the changed
documents as a `.pfrag` partial fragment (the same pattern as `TrackingTable` in
`mdb-sql-bridge`). Currently the decision is computed but full serialization is
used for all persists.

---

## Usage Example

```java
import ssg.mdb.nosql.bridge.NoSqlDialectFactory;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.dialects.mongodb.MongoQuery;
import ssg.pex.nosql.dialects.mongodb.MongoUpdate;

// Create factory backed by MDB
var factory = new NoSqlDialectFactory(fragmentStore, "public");

// MongoDB workflow
var mongo = factory.createMongoDb();
var orders = mongo.getMongoCollection("orders");

orders.insertOne(Document.of("orderId", 1, "status", "NEW", "amount", 99.99));
orders.insertOne(Document.of("orderId", 2, "status", "NEW", "amount", 45.00));

var newOrders = orders.find(MongoQuery.eq("status", "NEW")).toList();
orders.updateMany(MongoQuery.eq("status", "NEW"),
                  MongoUpdate.set("status", "PROCESSING"));

// Persist to MDB
MdbNoSqlDatabase mdbDb = factory.createDatabase(NoSqlDialect.MONGODB);
// ... insert via mdbDb.getCollection("orders") ...
mdbDb.commitAll();  // flush all collections to MDB fragments

// Reload on next startup
mdbDb.loadCollection("orders");

// Cassandra workflow
var cass = factory.createCassandra();
var session = cass.connect("inventory");
session.execute("CREATE TABLE items (id INT PRIMARY KEY, name TEXT, qty INT)");
session.execute("INSERT INTO items (id, name, qty) VALUES (1, 'Widget', 100)");
var rs = session.execute("SELECT * FROM items WHERE id = 1");
```

---

## Dependencies

```xml
<dependency>
    <groupId>ssg</groupId>
    <artifactId>pex-nosql-core</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>ssg</groupId>
    <artifactId>pex-nosql-dialects</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>ssg</groupId>
    <artifactId>mdb-api</artifactId>
    <version><!-- MDB version --></version>
</dependency>
```

---

## Conventions

- **Never serialize to MDB outside `MdbCollectionSerializer`** — all fragment writes must go through `MdbNoSqlDatabase.persistCollection()`
- **`SimpleJson` is the single JSON serializer** — do not add external JSON libraries
- **Tracking is per-collection** — each `TrackingNoSqlCollection` tracks its own modified IDs independently
- **`NoSqlDialectFactory` is the public API** — do not instantiate `MdbNoSqlDatabase` directly in application code
