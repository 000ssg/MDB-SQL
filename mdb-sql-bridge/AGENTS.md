# mdb-sql-bridge — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

Everything between MDB storage APIs and PEX-SQL's in-memory model. No
networking code — that lives in `mdb-sql-server-impl`.

## Module Invariants

- **No direct MDB writes outside `RowStore`** — all mutations mirror through
  `TrackingTable` → `RowStore` (addRow/removeRow/updateRow). Never call
  internal MDB APIs directly, never skip the mirror.
- **Type mapping is centralized** — `SqlTypeConversions` is the single source
  of truth for SQL↔MDB value translation (DATE→epoch days, TIMESTAMP→epoch ms,
  TIME→ms since midnight, DECIMAL/BLOB→BYTE_ARRAY). `MdbSchemaAdapter` owns
  the metadata side (descriptors ↔ PEX columns). Do not add type handling
  elsewhere.
- **Row ID contract** — SQL sees a single `long rowId`; MDB decomposes it into
  (fragmentId, rowIndex) internally. The bridge owns that decomposition.
- **Schema is lazy** — `MdbBackedSchema` loads table definitions from MDB on
  first `getTable()`; `hasTable()` checks in-memory only (MDB has no
  descriptor delete API — false-positive avoidance after DROP TABLE).
- **`DialectEngineFactory` is the public API** — it is the only class that
  creates engines; it centralises `ColumnStoreRowStore` / `MdbSchemaView` /
  `MdbSchemaEditor` wiring. Never bypass it.
- **Composition over inheritance for dialect engines** — `MdbDialectDatabase` /
  `OlapMdbDatabase` / `StreamingMdbDatabase` wrap `MdbSqlDatabase`, they do not
  inherit from other PEX database classes.
- **ON CONFLICT early-out fires before the dialect executor** — MDB's
  `RowStore` does not enforce uniqueness; the hash-index check in
  `tryOnConflictDoNothingEarlyOut()` is what makes
  `ON CONFLICT DO NOTHING` correct.

## Test Patterns

Unit tests are in-module (`src/test/java/ssg/mdb/sql/bridge/`); end-to-end
coverage lives in `mdb-sql-integration`. Tests use
`InMemoryFragmentStore` — volatile MDB storage, no filesystem setup.
Exception: `DistributedSqlNodeTest` runs a real 1-master + 1-remote cluster
(`FileFragmentStore`-backed stores in `@TempDir`, real sockets on ephemeral
ports; the master needs a FREE PORT PAIR because the coordination port is
`port() + 1`). Master-side reads of propagated deltas must use a FRESH
engine per read — `MdbBackedSchema` caches the `TrackingTable` per engine
instance (stale-cache trap). `MdbPredicateTranslatorTest` and
`MdbDdlBridgeTest` pin the two unreferenced classes (root ARCHITECTURE
limitation #1) standalone.
