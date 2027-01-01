# mdb-nosql-bridge — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

The NoSQL counterpart of `mdb-sql-bridge` — mirrors pex-nosql (document store
with MongoDB and Cassandra dialects) onto MDB fragment storage.

## Module Invariants

- **`NoSqlDialectFactory` is the public API** — do not instantiate
  `MdbNoSqlDatabase` directly in application code (mirrors
  `DialectEngineFactory`).
- **Never serialize to MDB outside `MdbCollectionSerializer`** — all fragment
  writes go through `MdbNoSqlDatabase.persistCollection()`.
- **`SimpleJson` is the single JSON serializer** — do not add external JSON
  libraries.
- **`TrackingNoSqlCollection` mirrors mutations** — every insert/update/delete
  must update the modified-`_id` tracking (partial-fragment analysis depends
  on it); `clearModifiedTracking()` only after a successful persist.
- **Fragment key layout** — collections live at
  `"" / namespace / nosql_<collection> / _data / 0`; do not change the layout
  without updating the serializer.

## Test Patterns

In-module unit tests live in `src/test/java/ssg/mdb/nosql/bridge/`
(`SimpleJsonTest`, `MdbCollectionSerializerTest`,
`TrackingNoSqlCollectionTest`, `NoSqlDialectFactoryTest`); the full NoSQL
feature matrix (CRUD, operators, aggregation, persistence, compliance) lives
in `mdb-nosql-integration`. All tests use `InMemoryFragmentStore` — volatile
MDB storage, no filesystem setup. `MdbCollectionSerializerTest` pins the
exact byte layout (big-endian lengths — the `ByteBuffer` default) and the
`_id`-is-not-in-the-JSON-slot contract; keep it in sync with any layout
change.
