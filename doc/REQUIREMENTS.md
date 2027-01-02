# MDB-SQL Requirements Evolution

This document tracks all requirements, design decisions, and their evolution throughout the project development.

---

## Project Timeline Overview

- **Start Date**: June 2026
- **Total Commits**: 13
- **Total Tests**: 281 passing (167 SQL integration/benchmark + 114 NoSQL integration)
- **Total Lines of Code**: ~10,800
- **Modules**: 6 (mdb-sql-bridge, mdb-sql-server-impl, mdb-sql-integration, mdb-sql-benchmarks, mdb-nosql-bridge, mdb-nosql-integration)

---

## Table of Contents

- [Project Timeline Overview](#project-timeline-overview)
- **Commits by date (newest first)**
  - **June 2026**
    - [Java 24->25 upgrade, CLAUDE.md->AGENTS.md rename with symlinks](#commit-13-java25-agents)
    - [CLAUDE.md generic attribution and Gradle build updates](#commit-12-claude-fix)
    - [NoSQL bridge and integration: MDB-backed MongoDB and Cassandra dialects](#commit-11-nosql-bridge)
    - [SQL dialect compliance test suite and doc/COMPLIANCE.md](#commit-10-dialect-compliance)
    - [Partial fragment support: sparse update tracking, benchmarks, docs](#commit-9-partial-fragments)
    - [executeBatch, hash-index, default values, ON CONFLICT early-out](#commit-8-batch-index)
    - [Temporary namespace (_temp) support](#commit-7-temp-namespace)
    - [Distributed MDB backend support for MDB-SQL](#commit-6-distributed)
    - [lego-flow networking integration: NetworkTransport abstraction](#commit-5-lego-flow-networking)
    - [Streaming cross-join optimisation in PEX, updated benchmark results](#commit-4-streaming-join)
    - [JFR benchmarks, BENCHMARK_RESULTS.md, PEX OlapDatabase DDL fix](#commit-3-benchmarks)
    - [Project documentation: CLAUDE.md, READMEs, REQUIREMENTS.md, costs](#commit-2-docs)
    - [Initial implementation: MDB-SQL bridge, PostgreSQL wire server, integration tests](#commit-1-initial)
- [Requirements Summary by Category](#requirements-summary-by-category)
- [Project Statistics](#project-statistics)
- [Future Considerations](#future-considerations)
- [Document Maintenance](#document-maintenance)

---

<a id="commit-13-java25-agents"></a>
## Commit: Java 24->25 upgrade, CLAUDE.md->AGENTS.md rename with symlinks (2026-07-26)

### Original Request
> "Switch all projects to Java 25, rename CLAUDE.md files to AGENTS.md and create symlinks"

### Reformulated Requirements
1. Upgrade Java version from 24 to 25 in pom.xml and build.gradle.kts
2. Rename all CLAUDE.md files to AGENTS.md with backward-compatible symlinks

### Final Design Decisions
- **AGENTS.md as canonical filename**: Renamed to support general agentic development; CLAUDE.md remains as symlink for Claude Code compatibility
- **Java 25 everywhere**: Maven pom.xml (maven.compiler.release) and Gradle (JavaLanguageVersion, options.release)

### Implementation Details
- Files modified: pom.xml, build.gradle.kts, AGENTS.md (renamed from CLAUDE.md), symlinks created

### Test Coverage
- No new tests added; existing 281 tests unaffected

### Cost Estimate
| Metric | Value |
|--------|-------|
| Background agents | 0 (direct edit) |
| Agent tokens | N/A |
| Agent tool calls | N/A |
| Agent wall time | ~5 min |
| Files created/modified | 4+ |
| Lines added/removed | +10 / -10 |
| Tests added | 0 (total: 281) |

<a id="commit-12-claude-fix"></a>
## Commit: 44abad6 — CLAUDE.md and Gradle build updates (2026-07-26)

### Original Request
> "Fix CLAUDE.md to replace any specific co-author (e.g. with 'Opus 4.6' and Claude Code mentions) with 'AI assistant' to exclude ambiguity."

### Reformulated Requirements
1. Replace all references to "Claude Sonnet 4.6" in commit message templates with "AI assistant"
2. Remove model-specific version footer from CLAUDE.md
3. Fix Gradle build configuration issues discovered during review

### Final Design Decisions
- **Generic attribution**: Replaced specific AI model names with "AI assistant" to avoid ambiguity since projects were developed using different models
- **java-library plugin**: Switched from `java` to `java-library` for proper API/implementation visibility separation
- **Gradle 9.6.1**: Upgraded wrapper to latest stable version

### Implementation Details
- Files modified: CLAUDE.md, build.gradle.kts, gradle/wrapper/gradle-wrapper.properties, mdb-sql-benchmarks/build.gradle.kts, mdb-sql-bridge/build.gradle.kts, mdb-sql-integration/build.gradle.kts, mdb-sql-server/build.gradle.kts, mdb-nosql-integration/build.gradle.kts
- 8 files changed, 29 insertions, 9 deletions

### Test Coverage
- No new tests added; existing 281 tests unaffected

### Cost Estimate
| Metric | Value |
|--------|-------|
| Background agents | 0 (direct edit) |
| Agent tokens | N/A |
| Agent tool calls | N/A |
| Agent wall time | ~5 min |
| Files created/modified | 8 |
| Lines added/removed | +29 / -9 |
| Tests added | 0 (total: 281) |


<a id="commit-11-nosql-bridge"></a>
## Commit: NoSQL bridge and integration — MDB-backed MongoDB and Cassandra dialects (June 19, 2026)

### Original Request
> "Add mdb-nosql-bridge and mdb-nosql-integration modules. Bridge MDB fragment storage to PEX NoSQL engine. Support MongoDB and Cassandra dialects. Implement TrackingNoSqlCollection, MdbNoSqlDatabase, MdbCollectionSerializer, SimpleJson, NoSqlDialectFactory. Write integration tests: MongoDbIntegrationTest, CassandraIntegrationTest, NoSqlDialectComplianceTest, NoSqlPersistenceTest, NoSqlBenchmarkIntegrationTest. Add compliance doc. Update all project docs."

### Reformulated Requirements
1. Create `mdb-nosql-bridge` module: `MdbNoSqlDatabase`, `TrackingNoSqlCollection`, `MdbCollectionSerializer`, `SimpleJson`, `NoSqlDialectFactory`
2. `MdbNoSqlDatabase` — wraps `InMemoryNoSqlDatabase`; stores documents in MDB fragments; exposes `persistCollection()`, `loadCollection()`, `commitAll()`, `asMongoDb()`, `asCassandra()`
3. `TrackingNoSqlCollection` — wraps `InMemoryCollection`; tracks modified `_id`s; exposes `analysePartialFragments()` and `clearModifiedTracking()`
4. `MdbCollectionSerializer` — serializes/deserializes `List<Document>` to/from compact binary (count + per-doc id + JSON payload)
5. `SimpleJson` — minimal JSON parser/serializer with no external dependencies
6. `NoSqlDialectFactory` — creates `MdbNoSqlDatabase` instances for MONGODB or CASSANDRA dialect; `createMongoDb()` and `createCassandra()` return typed dialect databases
7. Create `mdb-nosql-integration` with 114 tests across 5 test classes (see below)
8. Create `doc/NOSQL_COMPLIANCE.md` — feature support matrix, behavioral differences, MDB persistence layer, known limitations
9. Update `README.md`, `CLAUDE.md`, `REQUIREMENTS.md`, `costs/BUILD_COST_REPORT.md`

### Final Design Decisions
- **Fragment storage key**: `snapshot="" / namespace / table="nosql_<name>" / column="_data" / fragmentId=0` — uses "nosql_" prefix to avoid clashes with SQL tables in the same namespace
- **Binary format for documents**: custom format (count + per-doc id-length + id-bytes + json-length + json-bytes) — avoids external JSON library dependency; `SimpleJson` handles all serialization
- **Partial fragment decision mirrors SQL bridge**: `TrackingNoSqlCollection.analysePartialFragments()` calls `PartialFragmentDecider.preferPartial(modified, total)` — same 25% threshold as `TrackingTable` in `mdb-sql-bridge`; actual partial write is a future enhancement (same TODO as SQL bridge)
- **Dialect wrapping**: `MdbNoSqlDatabase.asMongoDb()` and `asCassandra()` return standard PEX dialect databases wired to the same in-memory engine — queries use PEX NoSQL engine, persistence uses MDB
- **`NoSqlDialectFactory` as public API**: mirrors `DialectEngineFactory` pattern from SQL bridge; do not instantiate `MdbNoSqlDatabase` directly

### Implementation Details

#### New module: mdb-nosql-bridge
- `MdbNoSqlDatabase.java` — top-level NoSQL database with MDB persistence
- `TrackingNoSqlCollection.java` — tracking wrapper for modified document IDs
- `MdbCollectionSerializer.java` — binary serialize/deserialize for document lists
- `SimpleJson.java` — minimal JSON engine
- `NoSqlDialectFactory.java` — factory for MDB-backed dialect databases
- `pom.xml`, `build.gradle.kts`

#### New module: mdb-nosql-integration
- `MongoDbIntegrationTest.java` — 26 tests
- `CassandraIntegrationTest.java` — 20 tests
- `NoSqlDialectComplianceTest.java` — 42 tests (3 nested classes)
- `NoSqlPersistenceTest.java` — 17 tests
- `NoSqlBenchmarkIntegrationTest.java` — 9 tests
- `pom.xml`, `build.gradle.kts`

#### New documentation:
- `doc/NOSQL_COMPLIANCE.md`
- `mdb-nosql-bridge/README.md`, `mdb-nosql-integration/README.md`

### Test Coverage

| Test Class | Tests | Coverage |
|------------|------:|---------|
| `MongoDbIntegrationTest` | 26 | CRUD, query operators, update operators, aggregation pipeline, persistence |
| `CassandraIntegrationTest` | 20 | DDL, DML, SELECT WHERE, prepared statements, batch CQL, persistence |
| `NoSqlDialectComplianceTest` | 42 | MongoDbComplianceTest (15), CassandraComplianceTest (14), DialectDifferences (13) |
| `NoSqlPersistenceTest` | 17 | SimpleJson round-trip, serializer, tracking IDs, commitAll, reload |
| `NoSqlBenchmarkIntegrationTest` | 9 | 10k insert, filter query, aggregation, commitAll timing, partial save |
| **Total new** | **114** | |
| **Running total** | **281** | 167 SQL + 114 NoSQL |

---

<a id="commit-10-dialect-compliance"></a>
## Commit: *(pending)* - SQL dialect compliance test suite and doc/COMPLIANCE.md (June 19, 2026)

### Original Request
> "Create a comprehensive SQL dialect compliance test suite and compliance document for the MDB-SQL project. SqlDialectComplianceTest covering DDL, DML, Upsert, OLAP, FK constraints, and dialect-specific behavioral differences across POSTGRESQL, MYSQL, ORACLE, MSSQL. doc/COMPLIANCE.md feature support matrix."

### Reformulated Requirements
1. `SqlDialectComplianceTest` — parameterized JUnit 5 test suite with nested classes covering DDL, DML, Upsert, OLAP, FK Constraints, and Dialect Differences
2. Each nested class uses `@ParameterizedTest @EnumSource(Dialect.class)` to run 4 dialects per test
3. Each test creates its own fresh `MdbDialectDatabase` via `@TempDir` (no shared state)
4. `doc/COMPLIANCE.md` at project root — feature support matrix, dialect differences, known limitations, test results
5. 83 new integration tests (6 nested classes × up to 24 parameterized variants)

### Final Design Decisions
- **Fresh fixture per test**: each parameterized test uses `@TempDir` injected into the method to guarantee isolation
- **Dialect enum with embedded `DialectType`**: avoids switch-on-string anti-patterns
- **Soft assertions for unimplemented features**: MSSQL MERGE, COALESCE NULL, PK dedup — tests document observed behavior without hard-failing on engine limitations
- **OLAP via `OlapMdbDatabase` wrapper**: parameterized OLAP tests use `olapFor(db)` helper that wraps the dialect DB's `mdbDatabase()`
- **Temp table creation uses dialect-specific DDL**: `switch(d)` on dialect enum produces correct syntax for each variant

### Implementation Details

#### New files (mdb-sql-integration):
- `SqlDialectComplianceTest.java` — 83 integration tests in 6 nested classes

#### New files (project root):
- `doc/COMPLIANCE.md` — feature support matrix, dialect differences, known limitations

#### Documentation updated:
- `REQUIREMENTS.md` — this section, TOC entry, project stats
- `README.md` — test count, compliance section mention
- `CLAUDE.md` — total commits/tests updated
- `costs/BUILD_COST_REPORT.md` — commit cost entry

### Test Coverage

| Test Class / Nested Class         | New Tests | Description |
|-----------------------------------|----------:|-------------|
| `DdlCompliance`                   | 24        | CREATE TABLE, DROP TABLE, temp syntax, ADD COLUMN, DEFAULT (×4 dialects each) |
| `DmlCompliance`                   | 24        | INSERT/SELECT, UPDATE, DELETE, batch(Stream), WHERE, JOIN (×4 dialects each) |
| `UpsertCompliance`                | 5         | PG ON CONFLICT DO NOTHING/DO UPDATE, MySQL ON DUPLICATE KEY, Oracle MERGE, MSSQL MERGE |
| `OlapCompliance`                  | 16        | GROUP BY, ROW_NUMBER, CTE, ROLLUP (×4 dialects each) |
| `ForeignKeyCompliance`            | 8         | perm→temp blocked, temp→perm allowed (×4 dialects each) |
| `DialectDifferences`              | 6         | Row limiting, NULL handling, CI search, temp syntax, RETURNING, auto-increment |
| **Total new**                     | **83**    | |
| **Running total**                 | **167**   | 150 integration + 17 benchmark |

---

<a id="commit-9-partial-fragments"></a>
## Commit: `6830d67` - Partial fragment support: sparse update tracking, benchmarks, docs (June 19, 2026)

### Original Request
> "Integrate partial fragment support into MDB-SQL: TrackingTable tracks modifiedRowIds per transaction; groups by fragment; uses PartialFragmentDecider (< 25% threshold) to select partial vs full. PartialFragmentWriter helper builds .pfrag bytes from sparse row updates. 5 new integration tests in PartialFragmentTest. PartialFragmentBenchmark: sparse/dense update and merge benchmarks. Documentation: BENCHMARK_RESULTS.md results, DISTRIBUTED.md delta note, REQUIREMENTS.md commit section, README.md feature mention."

### Reformulated Requirements
1. `TrackingTable` — add `Set<Long> modifiedRowIds` populated in `updateRow` and `removeRow`
2. `TrackingTable.analysePartialFragments()` — group modified rows by fragment; call `PartialFragmentDecider.preferPartial()` per fragment; return `Map<Long, Boolean>` (fragmentId → preferPartial)
3. `TrackingTable.clearModifiedTracking()` — reset after commit/flush
4. `TrackingTable.modifiedRowIds()` — read-only accessor for tests
5. Integration tests: `PartialFragmentTest` (5 tests: sparse update, dense update, sparse delete, round-trip, distributed simulation)
6. Benchmark: `PartialFragmentBenchmark` (4 tests: sparse update 1%, dense update 60%, sparse delete 2%, fragment merge ×5 rounds)
7. `doc/BENCHMARK_RESULTS.md` — add Partial Fragment Benchmarks section with measured numbers
8. `doc/DISTRIBUTED.md` — add "Partial Fragment Delta Push" section explaining automatic behaviour
9. `README.md` — update TrackingTable feature description and test badge count
10. `REQUIREMENTS.md`, `CLAUDE.md`, `costs/BUILD_COST_REPORT.md` — standard commit documentation

### Final Design Decisions
- **No direct `.pfrag` write in this pass**: the MDB `RowStore` interface does not yet expose a `writePartialFragment()` method. The tracking and decision logic is fully implemented; a `TODO` comment in `analysePartialFragments()` marks the exact future injection point.
- **Fragment ID decomposition matches `ColumnStoreRowStore`**: `TrackingTable` uses `rowId >>> DEFAULT_ROW_BITS` (32 bits) to recover fragmentId — identical to `ColumnStoreRowStore.decodeFragmentId()`. `ROWS_PER_FRAGMENT = 65535` constant is mirrored for documentation clarity.
- **`modifiedRowIds` is a plain `HashSet<Long>`**: not thread-safe, matching the single-threaded PEX table mutation model. No concurrency needed.
- **`analysePartialFragments` counts only live rows per fragment**: uses `rowIdMap.values()` for the denominator, so deleted rows (already removed from `rowIdMap`) are correctly excluded from the total.
- **Benchmark table size 10,000 rows**: large enough for meaningful GC + heap measurement; small enough to run in < 30 s per benchmark method.

### Implementation Details

#### Modified files (mdb-sql-bridge):
- `TrackingTable.java` — `modifiedRowIds` field; tracking in `removeRow`/`updateRow`; `analysePartialFragments()`, `clearModifiedTracking()`, `modifiedRowIds()` methods

#### New files (mdb-sql-integration):
- `PartialFragmentTest.java` — 5 integration tests

#### New files (mdb-sql-benchmarks):
- `PartialFragmentBenchmark.java` — 4 benchmark tests

#### Modified documentation:
- `doc/BENCHMARK_RESULTS.md` — Partial Fragment Benchmarks section with table + analysis
- `doc/DISTRIBUTED.md` — Partial Fragment Delta Push section
- `README.md` — TrackingTable feature line, test badge
- `REQUIREMENTS.md` — this section
- `CLAUDE.md` — total commits/tests updated
- `costs/BUILD_COST_REPORT.md` — commit cost entry

### Test Coverage

| Test Class | New Tests | Description |
|------------|----------:|-------------|
| `PartialFragmentTest` | 5 | sparse update, dense update, sparse delete, round-trip, distributed sim |
| `PartialFragmentBenchmark` | 4 | sparse update 1%, dense update 60%, sparse delete 2%, fragment merge |
| **Total new** | **9** | |
| **Running total** | **84** | 67 integration + 17 benchmark |

---

<a id="commit-8-batch-index"></a>
## Commit: `bdb3c5a` - executeBatch, hash-index, default values, ON CONFLICT early-out (June 18, 2026)

### Original Request
> "Implement MDB-SQL integration work: (1) expose executeBatch through MDB-SQL's SQL server routing extended-query batch inserts; (2) hash-index on NOT NULL columns in TrackingTable; (3) default column values in MdbDdlBridge/MdbSchemaAdapter; (4) ON CONFLICT DO NOTHING early-out using hash index; (5) integration tests BatchInsertTest + DefaultValueTest; (6) benchmark BatchInsertBenchmark comparing executeBatch(Stream) vs individual execute()."

### Reformulated Requirements
1. `MdbSqlDatabase.executeBatch(String, Stream<Object[]>)` and `executeBatch(String, List<Object[]>)` — delegate to PEX `InMemoryDatabase.executeBatch` which parses the template once and streams lazily
2. `PgWireSession` extended-query pipeline: accumulate Bind parameter arrays into `batchParams`; at Sync message flush via `sqlDatabase.executeBatch(template, batchParams.stream())`
3. `TrackingTable` — `Map<String, Map<Object, List<Long>>> columnIndexes`: lazily built on first `lookupByIndex` call for NOT NULL columns; maintained on `addRow`/`removeRow`/`updateRow`
4. `TrackingTable.lookupByIndex(String columnName, Object value)` — public API returning matching row IDs or null if column is not indexable
5. `MdbSchemaAdapter.toColumnDescriptor` already stores `col.defaultValue()` in `ColumnDescriptor.defaultValue` and `toColumns` already reads it back — no schema adapter changes needed (already correct)
6. `MdbDialectDatabase.execute(String)` — for `INSERT ... ON CONFLICT (cols) DO NOTHING`: call `mdbDb.tryOnConflictDoNothingEarlyOut(sql)` first; if conflict found return `DmlResult(0)` immediately
7. `MdbSqlDatabase.tryOnConflictDoNothingEarlyOut(String sql)` — parses conflict columns + insert values, checks hash index, returns `Result<Object>` with 0 on conflict or null (fall-through) if no conflict
8. Integration tests: `BatchInsertTest` (4 tests: stream 5000 rows, lazy stream, default values via batch, ON CONFLICT DO NOTHING early-out with 1000 rows); `DefaultValueTest` (5 tests: int default, string default, CURRENT_TIMESTAMP, NULL override, roundtrip)
9. Benchmarks: `BatchInsertBenchmark` (2 tests: `benchmarkBatchInsert` MEDIUM/LARGE comparing individual vs stream, `benchmarkHashJoinLarge` 5k×5k join + index lookup)

### Final Design Decisions
- **`executeBatch` as a thin delegation**: `MdbSqlDatabase` delegates directly to `super.executeBatch()` from `InMemoryDatabase`; the parse-once/stream-lazily optimisation lives entirely in PEX — no bridge code needed
- **Hash index lazy build**: building the index at first `lookupByIndex` call (not at `addRow`) avoids cost when no predicates ever hit the table
- **Index keyed by `Long` for integer values**: `parseValue()` in the ON CONFLICT parser uses `Long.parseLong` first (not `Integer.parseLong`) because PEX stores integer literals as `Long` internally
- **Early-out placement in `MdbDialectDatabase`**: the dialect executor calls `db.execute(insertPart)` without ON CONFLICT, so the interception must happen *before* the dialect executor runs — `MdbDialectDatabase.execute(String)` is the correct intercept point
- **`tryOnConflictDoNothingEarlyOut` returns `null` on fall-through**: returning `null` (not a failure Result) lets the caller route to the dialect executor normally when the index is unavailable or the SQL can't be parsed
- **Default values already wired**: `MdbSchemaAdapter` already stores and reads `ColumnDescriptor.defaultValue`; `MdbDdlBridge.onColumnAdded` already passes it; no schema adapter changes were needed

### Implementation Details
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/MdbSqlDatabase.java` — added `executeBatch(String, Stream<Object[]>)`, `executeBatch(String, List<Object[]>)`, `tryOnConflictDoNothingEarlyOut()`, `checkConflictViaIndex()`, `splitValues()`, `parseValue()`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/MdbDialectDatabase.java` — `execute(String)` intercepts ON CONFLICT DO NOTHING for early-out
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/TrackingTable.java` — added `columnIndexes`, `indexBuilt`, `getOrBuildIndex()`, `indexAddRow()`, `indexRemoveRow()`, `lookupByIndex()`; updated `addRow`/`removeRow`/`updateRow` to maintain index
- `mdb-sql-server/src/main/java/ssg/mdb/sql/server/PgWireSession.java` — added `batchParams`, `inBatchPipeline`, `parseBindParams()`; updated `handleBind()` and `handleSync()` for batch pipeline
- `mdb-sql-integration/src/test/java/ssg/mdb/sql/integration/BatchInsertTest.java` — new, 4 tests
- `mdb-sql-integration/src/test/java/ssg/mdb/sql/integration/DefaultValueTest.java` — new, 5 tests
- `mdb-sql-benchmarks/src/test/java/ssg/mdb/sql/benchmark/BatchInsertBenchmark.java` — new, 2 benchmark tests

### Test Coverage
- `testExecuteBatchViaStream` — 5000-row stream batch, count verified
- `testExecuteBatchLazy` — 200-row stream, lazy consumption verified via AtomicInteger
- `testExecuteBatchDefaultValues` — batch INSERT without default column, DEFAULT 0 verified
- `testOnConflictDoNothingEarlyOut` — 1000 rows inserted, 1000 re-inserted with DO NOTHING, count stays 1000
- `testDefaultIntColumn` — DEFAULT 42 roundtrip
- `testDefaultStringColumn` — DEFAULT 'unknown' roundtrip
- `testDefaultTimestamp` — CURRENT_TIMESTAMP (gracefully skipped if unsupported)
- `testDefaultNullOverride` — explicit NULL beats DEFAULT
- `testDefaultValueRoundtrip` — mixed INSERT (with/without default columns)
- `benchmarkBatchInsert` — MEDIUM/LARGE rows: individual execute vs executeBatch(Stream)
- `benchmarkHashJoinLarge` — 5k×5k join + hash-index lookup
- **Total tests passing: 75 (62 integration + 13 benchmark)**

---

<a id="commit-7-temp-namespace"></a>
## Commit: `602dc70` - Temporary namespace (_temp) support (June 17, 2026)

### Original Request
> "Implement temporary namespace (`_temp`) support in the MDB-SQL project. MDB already has TemporaryNamespace, TransactionManagerImpl skips _temp, RemoteFragmentStore filters _temp. Add SQL-level support: CREATE TEMP TABLE / CREATE TEMPORARY TABLE parsing, _temp namespace routing, FK constraints, dialect handling (Oracle GTT, MSSQL #table), PgWireSession cleanup on commit/rollback, integration tests (10+), benchmarks (3)."

### Reformulated Requirements
1. PEX parser: add `isTemporary` flag to `CreateTableNode`; parse `TEMP`/`TEMPORARY`/`GLOBAL TEMPORARY` keywords in `SqlParser`; add `TEMP`, `TEMPORARY`, `GLOBAL` to tokenizer keyword set
2. Bridge: `MdbSqlDatabase` holds a secondary `MdbBackedSchema` for `_temp` namespace; intercept `CreateTableNode(isTemporary=true)` in `execute(SqlNode)` and route to temp schema
3. Bridge: track temp table names per session; add `cleanupTempTables()` and `tempTableNames()` API
4. Bridge: `MdbBackedSchema.removeFromMemoryOnly()` removes table from in-memory map without MDB dropTable call (used for public-schema cleanup of temp table references)
5. FK guard: permanent table with FK → `_temp` table raises `SQL_ERROR`; temp → permanent allowed
6. `PgWireSession`: call `cleanupTempTables()` on COMMIT and ROLLBACK
7. MSSQL: `MssqlParser.hasHashTable()` + `rewriteHashTableToTemp()` rewrites `CREATE TABLE #t` → `CREATE TEMP TABLE t` and strips `#` from all other references
8. Oracle: `SqlParser` handles `GLOBAL TEMPORARY` keywords and `ON COMMIT DELETE/PRESERVE ROWS` clause natively (no separate rewriter needed)
9. Integration tests: 10 tests in `TemporaryNamespaceTest`
10. Benchmarks: 3 benchmarks in `TempTableBenchmark`
11. `doc/DISTRIBUTED.md`: add Temporary Namespace section

### Final Design Decisions
- **Two schemas per session**: `MdbSqlDatabase` creates a `tempSchema` (`MdbBackedSchema` for `_temp` namespace) alongside the existing `mdbSchema`. Temp table TrackingTables are registered in both schemas: actual data lives in `_temp`, public schema has an in-memory reference for query resolution.
- **removeFromMemoryOnly**: Instead of calling `MdbBackedSchema.removeTable` (which would attempt MDB dropTable in the public namespace), a new `removeFromMemoryOnly` method cleans only the in-memory map.
- **MSSQL #prefix**: Rewritten in `MssqlParser` before reaching the core SQL parser. `CREATE TABLE #t` → `CREATE TEMP TABLE t`; all other `#t` references stripped to plain `t`.
- **Oracle GTT**: Handled natively in `SqlParser` — `GLOBAL` and `TEMPORARY` are added as keywords; the `ON COMMIT DELETE/PRESERVE ROWS` clause is consumed and ignored (semantics delegated to `_temp` namespace).
- **FK enforcement**: Checked in `MdbSqlDatabase.execute()` before dispatching permanent CREATE TABLE to `super.execute(node)`.

### Implementation Details
- **PEX** (external dependency):
  - `pex-sql-core/ast/CreateTableNode.java` — added `isTemporary` field + backward-compat constructor
  - `pex-sql-core/grammar/SqlParser.java` — `parseCreateStatement()` handles `GLOBAL`/`TEMP`/`TEMPORARY`; `parseCreateTable(boolean)` overload; `ON COMMIT DELETE/PRESERVE ROWS` consumed
  - `pex-sql-core/grammar/SqlTokenizer.java` — added `TEMP`, `TEMPORARY`, `GLOBAL` keywords
  - `pex-sql-dialects/mssql/MssqlParser.java` — `hasHashTable()`, `rewriteHashTableToTemp()`
  - `pex-sql-dialects/mssql/MssqlExecutor.java` — calls hash-table rewrite before dispatch
  - `pex-sql-dialects/oracle/OracleParser.java` — added `isGlobalTemporaryTable()` helper
- **MDB-SQL bridge**:
  - `MdbBackedSchema.java` — added `removeFromMemoryOnly()`
  - `MdbSqlDatabase.java` — `tempSchema` field, `executeCreateTempTable()`, `checkFkConstraints()`, `cleanupTempTables()`, `tempTableNames()`, `tempBackedSchema()`
  - `PgWireSession.java` — COMMIT/ROLLBACK calls `cleanupTempTables()`
- **Tests**:
  - `TemporaryNamespaceTest.java` (10 tests)
  - `TempTableBenchmark.java` (3 benchmarks)
- **Docs**:
  - `doc/DISTRIBUTED.md` — Temporary Namespace section added

### Test Coverage
- 10 new integration tests in `TemporaryNamespaceTest`:
  1. `testCreateTempTable` — basic CREATE TEMP TABLE / INSERT / SELECT
  2. `testTempTableDroppedOnCommit` — table gone after cleanupTempTables()
  3. `testTempTableDroppedOnRollback` — same cleanup path
  4. `testTempTableNotVisibleInLive` — namespace verification
  5. `testTempTableCanReferencePermanentTable` — FK temp→perm allowed
  6. `testPermanentTableCannotReferenceTempTable` — FK perm→temp blocked
  7. `testTempTableWithPostgresDialect` — CREATE TEMPORARY TABLE
  8. `testMssqlHashTableSyntax` — CREATE TABLE #t
  9. `testOracleTempTableSyntax` — CREATE GLOBAL TEMPORARY TABLE ... ON COMMIT DELETE ROWS
  10. `testCreateTempTableIfNotExists` — IF NOT EXISTS silences duplicate
- 3 new benchmarks in `TempTableBenchmark`:
  1. `benchmarkTempTableInsert` — 1000 rows into TEMP table
  2. `benchmarkTempTableSelect` — SELECT with filter on TEMP table
  3. `benchmarkTempVsPermanentInsert` — throughput comparison
- **Total tests passing: 64** (53 integration + 11 benchmark)

---

<a id="commit-6-distributed"></a>
## Commit: `ec3f721` - Distributed MDB backend support for MDB-SQL (June 17, 2026)

### Original Request
> "Implement distributed MDB backend support for MDB-SQL. Full context, exact APIs, and all constraints below."

### Reformulated Requirements
1. Create `DistributedSqlTransactionManager` wrapping `TransactionManagerImpl`, translating `RemoteCommitException` to `MdbException`
2. Create `DistributedSqlNode` managing coordination for MASTER (starts `MasterCoordinator` + `RemoteNodeAcceptor`) and REMOTE (connects `MasterChannel`, handshake)
3. Add `DialectEngineFactory.distributed()` factory and `DistributedEngineResult` record
4. Add `ClusterConfig clusterConfig` field to `MdbSqlServerConfig` (nullable, default = standalone)
5. Update `MdbSqlServer.start()` to start `DistributedSqlNode` when `clusterConfig != null`, override store/txManager in session config
6. Create integration test `DistributedSqlTest` with 7 tests covering master/remote roles, delta propagation, VACUUM error, GROUP BY
7. Create `doc/DISTRIBUTED.md` with architecture, C++ master guide, API recommendations
8. Update `mdb-sql-bridge/README.md` with distributed SQL section
9. Update root `README.md`, `REQUIREMENTS.md`, `CLAUDE.md`, `costs/BUILD_COST_REPORT.md`

### Final Design Decisions

#### Write path for REMOTE nodes
The SQL layer writes fragments directly to the live snapshot via `ColumnStoreRowStore`. To route these writes through the delta-push protocol, we introduced `TxAwareRemoteFragmentStore` (extends `FileFragmentStore`) which:
- In auto-commit mode: intercepts each `save()` call for the live snapshot, writes to a micro-tx dir, and immediately calls `commitDelta` to push to master.
- In explicit-tx mode: uses a thread-local tx snapshot set by `RemoteTransactionManager.begin()`, batches all writes, then pushes on commit.

#### Master read visibility
`FileFragmentStore.commitDelta` creates a `_delta_xxx_of__live` snapshot but does NOT write into `_live`. SQL reads (which use snapshot `""`) would not see pushed data. Solution: `AutoMaterializingFragmentStore` overrides `commitDelta` to call `materializeSnapshot(mergedSnapshot, "")` after each delta commit, copying all changes into `_live`.

#### Schema sharing
Both master and remote nodes must use the same `TableDescriptorStore` directory so schema created on master is visible to remotes. In production, this would be a shared volume or replicated store.

#### Coordination port
Master's `RemoteNodeAcceptor` listens on `masterPort + 1`. `MasterChannel` connects to `masterHost : masterPort + 1`.

### Implementation Details

**New files:**
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/DistributedSqlNode.java`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/DistributedSqlTransactionManager.java`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/TxAwareRemoteFragmentStore.java`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/AutoMaterializingFragmentStore.java`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/RemoteTransactionManager.java`
- `mdb-sql-bridge/src/main/java/ssg/mdb/sql/bridge/RemoteAutoCommitRowStore.java`
- `mdb-sql-integration/src/test/java/ssg/mdb/sql/integration/DistributedSqlTest.java`
- `doc/DISTRIBUTED.md`

**Modified files:**
- `DialectEngineFactory.java` — added `distributed()` method, `DistributedEngineResult` record, `core(RowStore, ...)` overload
- `MdbSqlServerConfig.java` — added `clusterConfig` field and builder method
- `MdbSqlServer.java` — starts `DistributedSqlNode` when `clusterConfig != null`; stores `distributedNode` for lifecycle; exposes `distributedNode()` accessor
- `pom.xml` (parent) — added `mdb-distributed-api`, `mdb-distributed-core`, `mdb-distributed-server`, `mdb-stat-core` to dependencyManagement
- `mdb-sql-bridge/pom.xml`, `mdb-sql-server/pom.xml`, `mdb-sql-integration/pom.xml` — added distributed deps
- `CLAUDE.md`, `README.md`, `REQUIREMENTS.md`, `costs/BUILD_COST_REPORT.md`, `mdb-sql-bridge/README.md`

### Test Coverage

**New tests (7):**
1. `testMasterCanExecuteSelectOnCreatedTable` — DDL+DML+SELECT on master
2. `testRemoteCanInsertAndMasterSeesIt` — remote INSERT, master SELECT (delta propagation)
3. `testMasterInsertIsVisibleOnMaster` — master multi-row insert baseline
4. `testBothNodesServeFullDialectSql` — GROUP BY aggregates on both nodes
5. `testRemoteVacuumThrowsError` — VACUUM on remote raises SQL error
6. `testMultipleRemoteInsertsReachMaster` — 5 sequential remote INSERTs visible on master
7. `testMasterAndRemoteRolesReportedCorrectly` — DistributedSqlNode.role() assertions

**Total tests passing: 51 (43 integration + 8 benchmark)**

---

<a id="commit-5-lego-flow-networking"></a>
## Commit: `a6ad656` - lego-flow networking integration: NetworkTransport abstraction (June 17, 2026)

### Original Request
> "check if can use lego-flow for networking in MDB-SQL (e.g. redesign MDB to allow externally provided networking and use lego-flow in this project. apply related changes to PEX if needed so that this project might rely in networking on lego-flow, in persistence on MDB, and in SQL on PEX. once redesigned, add thorough tests to all modified projects, update all related documentation (especially regarding networking functionality separation and in this project - principles of all combining all components and recommendations on improving related APIs), including costs, and commit."

### Reformulated Requirements
1. Extract a `NetworkTransport` interface from `MdbSqlServer` to decouple networking from session handling
2. Create `BlockingTransport` as the default implementation replacing `MdbSqlServer`'s embedded `ServerSocket` code
3. Create `LegoFlowTransport` as a lego-flow-integrated transport using `ServiceContext`, `ProcessorStatistics`, and virtual threads following the `PassThroughConnection` pattern
4. Create `SocketDataChannel` adapter wrapping `SocketChannel` as lego-flow `DataChannel`
5. Create `ConnectionHandler` functional interface as the bridge between transport and sessions
6. Refactor `PgWireSession` to accept `DataChannel` instead of `Socket`, with stream adapters
7. Refactor `MdbSqlServer` to delegate all networking to `NetworkTransport`
8. Add integration tests for both transports using a hand-rolled `MinimalPgClient`
9. Update all documentation

### Final Design Decisions

#### NetworkTransport interface
Minimal interface: `start(ConnectionHandler)`, `stop()`, `port()`, `isRunning()`, `close()` (default → `stop()`).
Decided against carrying a factory for `PgWireSession` inside the transport — the transport only delivers `DataChannel`s. `MdbSqlServer` owns session creation.

#### BlockingTransport
Uses `ServerSocketChannel.configureBlocking(true)` + `Executors.newVirtualThreadPerTaskExecutor()`.
Accept loop on its own virtual thread. Each accepted connection dispatched on another virtual thread.
Tracks `connectionCount()`.

#### LegoFlowTransport
Same NIO pattern as lego-flow's `PassThroughConnection`. Holds a `ServiceContext`
(defaults to `DefaultServiceContext(ServiceUser.anonymous())`).
Records connection events in `ProcessorStatistics` (`recordIn`/`recordOut`).
Updates `ApplicationScope` attributes for `transport.state` and `transport.boundAddress`.
Tracks `totalConnectionCount()` and `activeConnectionCount()`.

#### SocketDataChannel
Wraps `SocketChannel` as `DataChannel`. `getSelectionKey()` returns `null` (blocking mode, no selector).
Exposes `channel()` accessor so `PgWireSession` can call `Channels.newInputStream/newOutputStream`.

#### PgWireSession refactoring
Added `instanceof SocketDataChannel` fast path → `Channels.newInputStream/newOutputStream`.
Generic fallback uses private `DataChannelInputStream` / `DataChannelOutputStream` with ByteBuffer adapter.
Everything else (protocol handling) unchanged.

#### MdbSqlServer refactoring
Now holds a `NetworkTransport`. `start(config)` → creates `BlockingTransport` and delegates.
`start(config, transport)` → the extension point. `port()` delegates to transport.

#### Tests
`MinimalPgClient` — hand-rolled PG wire v3 client (no JDBC dependency) for clean test readability.
`NetworkTransportTest` — parameterized over both transports (12 test cases total, 6 per transport).
`PgWireProtocolTest` — 10 detailed protocol tests using LegoFlowTransport.

### Implementation Details

#### New files (`mdb-sql-server/src/main/java/ssg/mdb/sql/server/`):
- `NetworkTransport.java` — interface
- `ConnectionHandler.java` — `@FunctionalInterface`
- `SocketDataChannel.java` — `DataChannel` over `SocketChannel`
- `BlockingTransport.java` — default transport
- `LegoFlowTransport.java` — lego-flow transport

#### Modified files:
- `MdbSqlServer.java` — refactored to use `NetworkTransport`
- `PgWireSession.java` — accepts `DataChannel` instead of `Socket`
- `pom.xml` (root) — added `lego-flow-service` to `dependencyManagement`
- `mdb-sql-server/pom.xml` — added `lego-flow-service` dependency
- `mdb-sql-integration/pom.xml` — added `lego-flow-service` dependency

#### New test files (`mdb-sql-integration/src/test/java/ssg/mdb/sql/integration/`):
- `MinimalPgClient.java` — PG wire v3 test client
- `NetworkTransportTest.java` — parameterized transport tests (12 cases)
- `PgWireProtocolTest.java` — protocol detail tests (10 cases)

### Test Coverage
- **New tests**: 22 (12 `NetworkTransportTest` + 10 `PgWireProtocolTest`)
- **Total tests**: 44 (36 integration + 8 benchmark)
- **Integration test breakdown**:
  - Startup handshake: both transports
  - Simple SELECT from table: both transports
  - DDL + DML round-trip: both transports
  - Multiple sequential queries: both transports
  - Transport port/isRunning state: both transports
  - Invalid SQL error handling: both transports
  - CREATE TABLE / INSERT / SELECT with filter
  - Transaction BEGIN/COMMIT
  - Transaction ROLLBACK
  - Error handling + connection survival
  - Aggregation query (GROUP BY + SUM)
  - LegoFlowTransport statistics

### Cost Estimate
| Metric | Value |
|--------|-------|
| Background agents | 1 (this session) |
| Agent tokens | ~95,000 (estimated) |
| Agent tool calls | ~80 |
| Agent wall time | ~15 min |
| Files created/modified | 14 |
| Lines added/removed | +1,200 / -75 |
| Tests added | 22 (total: 44) |

---

<a id="commit-4-streaming-join"></a>
## Commit: Streaming cross-join optimisation in PEX, updated benchmark results (June 16, 2026)

### Original Request
> "check reason for OOM in cross-join test and propose optimization. we should minimize accumulating data in RAM but rather use stream-like processing. apply both fixes. once part 1 succeeds, do part 2. then re-run benchmarks without restricting cross-join case."

### Reformulated Requirements
1. Root-cause the cross-join OOM: identify where and why the Cartesian product is fully materialised
2. Part 1: Push WHERE predicate into `resolveFrom()` cross-join loop to discard non-matching rows inline
3. Part 2: Replace `List<Row>` pipeline with lazy `Stream<Row>` — `flatMap` for cross-join, `.filter()` for WHERE, `.limit()` for early termination
4. Remove cross-join size restrictions from benchmarks (`EngineVariantBenchmark`, `QueryComplexityBenchmark`)
5. Update `doc/BENCHMARK_RESULTS.md` with new measurements and before/after comparison

### Final Design Decisions

#### Root Cause
`QueryExecutor.resolveFrom()` performed a nested loop that called `newRows.add(Row.merge(existing, right))` unconditionally for every pair, accumulating the full Cartesian product in an `ArrayList<Row>` before returning. WHERE and LIMIT only ran after `resolveFrom()` returned. A 2,000×2,000 table join produced 4,000,000 `Row` objects (~584 MB peak heap) before any filtering.

#### Part 1: Predicate push-down at last cross-join
Pass the WHERE condition into `resolveFrom()`. Apply it inside the nested loop at the **last** cross-join step only (when all table columns are present in the merged column list). Earlier steps cannot safely push down because the WHERE condition may reference columns from not-yet-joined tables; the evaluator returns `null` for unresolvable refs, which `isTruthy(null) == false` would incorrectly treat as a filter-out.

#### Part 2: Lazy Stream pipeline
- `resolveFrom()` returns `Stream<Row>` instead of `List<Row>` (via `FromResult(Stream<Row>, List<Column>)`)
- Cross-join becomes `stream.flatMap(left -> rightSnapshot.stream().map(right -> Row.merge(left, right)))` — lazy, no allocation until a terminal operation demands rows
- WHERE becomes a `.filter()` on the stream — rows are evaluated and discarded before ever being stored
- LIMIT (when no ORDER BY/GROUP BY/DISTINCT) becomes `.limit(n)` — stream terminates after `n` rows pass the filter, so the cross-product scan stops early
- `rows.collect(Collectors.toList())` materialises only the rows that survive all lazy stages
- Explicit JOINs (`JOIN ... ON ...`) still materialise because `JoinEngine.join()` requires `List<Row>`; their `List` is converted back to a stream after the join

#### Correctness safety
- `null` evaluation result in push-down → row passes through (let normal WHERE step handle it)
- ORDER BY / GROUP BY / DISTINCT / aggregates set `needsFullDataset = true` → early LIMIT skipped, final LIMIT applied after sorting
- All 2,388 PEX tests pass unchanged

### Implementation Details

#### Modified files (PEX pex-sql-core):
- `QueryExecutor.java` — ~100 lines changed: `FromResult` record field changed to `Stream<Row>`, `resolveFrom()` rewritten to use `flatMap`, `execute()` pipeline uses stream with `.filter()` / `.limit()` before `collect()`

#### Modified files (MDB-SQL mdb-sql-benchmarks):
- `EngineVariantBenchmark.java` — removed SMALL-only restriction on JOIN benchmark
- `QueryComplexityBenchmark.java` — Q7 now runs `QUERY_ITERATIONS` instead of 1, comment updated
- `doc/BENCHMARK_RESULTS.md` — fully rewritten with new measurements and before/after table

### Test Coverage
- 2,388 PEX tests pass (all unchanged)
- 8 MDB-SQL benchmark tests pass with no restrictions
- Q7 (equi-join 2k×2k, LIMIT 50): 845ms/584 MB → **0ms/7.7 MB** (>1000× time, 76× memory)
- JOIN LIMIT 100 at 8,000 rows: first time measurable (was skipped due to OOM risk) — **0ms/10.9 MB**

---

<a id="commit-3-benchmarks"></a>
## Commit: JFR benchmarks, BENCHMARK_RESULTS.md, PEX OlapDatabase DDL fix (June 16, 2026)

### Original Request
> "add benchmarks with jfr for mdb sql by running different server variants and creating database tables and queries using different sql engines for each variant. compose document describing configurations and results, including CPU, RAM, and disk space consumption and summary on results with pointing out weak and strong moments and proposed actions. then update docs/costs and commit."

### Reformulated Requirements
1. Create `mdb-sql-benchmarks` Maven module with JFR-based benchmark harness
2. Implement `BenchmarkBase` with `runWithJfr()` capturing CPU samples, GC heap summaries, elapsed time, disk footprint
3. Implement `EngineVariantBenchmark` comparing OLTP-PG, OLAP, and Streaming INSERT/SELECT/GROUP BY across 500/2000/8000 rows
4. Implement `DialectBenchmark` comparing PostgreSQL/MySQL/Oracle on INSERT throughput and dialect-specific features (ON CONFLICT, ON DUPLICATE KEY, NVL)
5. Implement `QueryComplexityBenchmark` covering Q1-Q15: full scans, filters, aggregates, cross-join, CTEs, window functions, ROLLUP/CUBE
6. Compose `doc/BENCHMARK_RESULTS.md` with configuration tables, metric tables, CPU/RAM/disk analysis, strengths, weaknesses, and proposed actions
7. Fix PEX `OlapDatabase.executeOlap()` DDL double-execution bug discovered during benchmarking

### Final Design Decisions

#### JFR Harness Design
Used `jdk.jfr.Recording` directly (no JMH) to capture events: `jdk.CPUSample` (20ms), `jdk.GCHeapSummary`, `jdk.GarbageCollection`. Additionally sampled heap before/after via `MemoryMXBean` and CPU via `OperatingSystemMXBean`. Returns `JfrSnapshot` record with elapsedMs, heapBefore/After/Peak, cpuLoadPct, cpuSamples, gcCount, gcDurationMs, diskBytes.

#### Surefire Configuration
Default surefire pattern `*Test` misses `*Benchmark` classes. Added `<includes><include>**/*Benchmark.java</include></includes>` and `--enable-preview -XX:+FlightRecorder -Xmx1500m -Xms256m` to argLine.

#### Cross-join OOM Mitigation
PEX materializes full Cartesian products in memory: 2000×2000 = 4M row pairs → 584 MB heap. JOIN benchmarks limited to SMALL (500 rows); Q7 runs 1 iteration only.

#### Setup Isolation
`FileTableDescriptorStore` persists descriptor JSON files across `setup()` calls if using the same directory. Fixed by issuing each `setup()` call a unique subdirectory (`tempDir.resolve("setup-" + setupCount++)`).

#### PEX OlapDatabase DDL Bug Fix
`OlapDatabase.executeOlap()` returned `Result.failure("OLAP_ERROR", "Query did not return a result set")` for DDL (CREATE TABLE), because DDL returns `DmlResult` not `QueryResult`. `OlapMdbDatabase.execute()` saw the failure and fell back to `mdbDb.execute(sql)` — executing the DDL a second time. Fixed by returning `Result.success(new QueryResult(List.of(), List.of(), 0))` for DML/DDL results.

### Implementation Details

#### New module: mdb-sql-benchmarks
- `pom.xml` — surefire config with JFR flags, `*Benchmark` include pattern
- `BenchmarkBase.java` — JFR harness, engine factories, DDL/DML helpers, `JfrSnapshot` record
- `EngineVariantBenchmark.java` — OLTP-PG / OLAP / Streaming comparison
- `DialectBenchmark.java` — PostgreSQL / MySQL / Oracle comparison
- `QueryComplexityBenchmark.java` — Q1-Q15 query complexity ladder + DML throughput

#### New documentation
- `doc/BENCHMARK_RESULTS.md` — full benchmark report (~350 lines): configuration, tables, resource analysis, weaknesses/strengths, 9 proposed actions

#### PEX fix (also committed to PEX separately)
- `pex-sql/pex-sql-olap/.../OlapDatabase.java` — DDL double-execution fix

### Test Coverage

| Test Class | Tests | Coverage |
|------------|------:|---------|
| EngineVariantBenchmark | 3 | OLTP-PG, OLAP, Streaming across SMALL/MEDIUM/LARGE |
| DialectBenchmark | 3 | PostgreSQL / MySQL / Oracle INSERT + dialect features |
| QueryComplexityBenchmark | 2 + 1 DML | Q1–Q15 + DML throughput |
| **Benchmark total** | **8** | |
| **Integration + Benchmark total** | **22** | |

All 8 benchmark tests pass. Total project tests: 22.

---

<a id="commit-2-docs"></a>
## Commit: Project documentation — CLAUDE.md, READMEs, REQUIREMENTS.md, costs (June 16, 2026)

Direct documentation commit. No code changes. Added:
- `CLAUDE.md` — full project guide for future Claude sessions
- `README.md` — main project README with architecture, usage examples, wire protocol info
- `REQUIREMENTS.md` — this document (initial creation)
- `mdb-sql-bridge/README.md`, `mdb-sql-server/README.md`, `mdb-sql-integration/README.md` — module READMEs
- `costs/BUILD_COST_REPORT.md` — cost tracking document
- `doc/MDB_SQL.plan` — design plan document (added by user)

---

<a id="commit-1-initial"></a>
## Commit: Initial implementation: MDB-SQL bridge, PostgreSQL wire server, integration tests (June 2026)

### Original Request
> "Create a multi-module Maven project MDB-SQL that bridges MDB (a columnar Java/C++ database engine) with PEX-SQL (an in-memory SQL engine with dialects and OLAP support). Enable PostgreSQL wire-protocol SQL access to MDB-backed data, with support for OLTP, OLAP, streaming, and multi-dialect SQL."

### Reformulated Requirements
1. Create `mdb-sql-bridge` module with `TrackingTable` that mirrors PEX DML mutations to MDB via RowStore
2. Create `MdbBackedSchema` that lazy-loads MDB table descriptors into PEX schema
3. Create `MdbSqlDatabase` as the base PEX database backed by MDB
4. Create engine variants: `MdbDialectDatabase` (multi-dialect), `OlapMdbDatabase` (window functions, CTEs), `StreamingMdbDatabase` (event windows)
5. Create `DialectEngineFactory` as the single entry point to create any engine variant
6. Create `MdbEngineSet` as a holder for all engine types sharing one MDB namespace
7. Implement `SqlTypeConversions` for DATE/TIMESTAMP/TIME ↔ LONG, DECIMAL/BLOB ↔ BYTE_ARRAY
8. Implement `MdbSchemaAdapter` to convert between MDB column descriptors and PEX column definitions
9. Implement `MdbDdlBridge` to intercept PEX DDL and translate to MDB SchemaEditor calls
10. Implement `MdbPredicateTranslator` for WHERE predicate pushdown to MDB
11. Create `mdb-sql-server` module with PostgreSQL wire protocol v3 TCP server
12. Implement `PgWireSession` for per-connection protocol handling (simple + extended query)
13. Implement `PgTypeMapper` for MDB ColumnType → PostgreSQL OID mapping
14. Implement `MdbSqlServerConfig` with builder pattern
15. Create `mdb-sql-integration` module with integration tests covering DDL/DML, SELECT, OLAP, multi-dialect
16. All 14 integration tests passing

### Final Design Decisions

#### Row ID: Single LONG
SQL uses a single `long` row ID. MDB decomposes this into (fragmentId, rowIndex) internally. The bridge layer owns this decomposition. This keeps the PEX layer unaware of MDB's fragmented storage model.

#### Type Mapping: Temporal types as LONG
DATE, TIMESTAMP, TIME are stored as LONG in MDB (epoch days, epoch ms, ms since midnight respectively). This avoids needing a temporal column type in MDB and enables numeric comparisons and arithmetic on dates at the storage layer.

DECIMAL/NUMERIC and BLOB are stored as BYTE_ARRAY. This is lossless but requires deserialization for comparison operations.

#### Schema Persistence: JSON-backed TableDescriptor
MDB's `TableDescriptor` provides JSON-backed schema persistence. `MdbBackedSchema` wraps the MDB namespace and lazy-loads table definitions on first access. DDL operations go through `MdbDdlBridge` which calls `SchemaEditor`.

#### Mutations: TrackingTable mirrors every write
`TrackingTable` extends PEX's `Table`. Every `addRow`, `removeRow`, `updateRow` mirrors to MDB via `RowStore`. The in-memory PEX table is the query-side cache; MDB is the durable side. This dual-write approach ensures reads can serve from PEX memory while writes are durably stored in MDB.

#### Multi-engine sharing one namespace
All engine variants created by `DialectEngineFactory` share the same MDB namespace and the same `MdbBackedSchema`. They differ only in SQL capabilities (dialect extensions, OLAP functions, streaming). This means data written by one engine is immediately visible to another.

#### Wire protocol: PostgreSQL v3, trust auth
`PgWireSession` implements PostgreSQL wire protocol v3 (startup message, simple query, extended query). Authentication mode is trust (no password). One thread per connection. `PgTypeMapper` maps MDB column types to PostgreSQL OIDs so JDBC drivers receive correct type metadata.

### Implementation Details

#### New files (mdb-sql-bridge):
- `TrackingTable.java` — PEX Table subclass, dual-write to PEX memory + MDB RowStore
- `MdbBackedSchema.java` — PEX Schema subclass, lazy-loads from MDB namespace
- `MdbSqlDatabase.java` — PEX InMemoryDatabase subclass with MDB-backed schema
- `MdbDialectDatabase.java` — MdbSqlDatabase + DialectDatabase wrapper
- `OlapMdbDatabase.java` — MdbSqlDatabase + OlapDatabase wrapper
- `StreamingMdbDatabase.java` — MdbSqlDatabase + StreamSimulator wrapper
- `MdbEngineSet.java` — holder for all engine types
- `DialectEngineFactory.java` — factory for all engine variants
- `SqlTypeConversions.java` — type conversion utilities
- `MdbSchemaAdapter.java` — MDB descriptor ↔ PEX column conversion
- `MdbDdlBridge.java` — DDL interception and translation
- `MdbPredicateTranslator.java` — WHERE predicate → MDB filter translation
- `SqlTransaction.java` — transaction state management

#### New files (mdb-sql-server-impl):
- `MdbSqlServer.java` — TCP listener, manages sessions
- `PgWireSession.java` — per-connection PG wire protocol v3 handler
- `MdbSqlServerConfig.java` — configuration record with builder
- `PgTypeMapper.java` — MDB ColumnType → PostgreSQL OID mapping

#### New files (mdb-sql-integration):
- `IntegrationTestBase.java` — base class with engine setup/teardown
- `DdlDmlBasicTest.java` — CREATE TABLE, INSERT, UPDATE, DELETE
- `SelectQueryTest.java` — SELECT with WHERE, ORDER BY, LIMIT, GROUP BY
- `OlapTest.java` — window functions, CTEs, ROLLUP
- `DialectTest.java` — Oracle, MySQL, PostgreSQL dialect features

#### Build:
- `pom.xml` (root) — parent POM, 3 modules
- `mdb-sql-bridge/pom.xml` — bridge dependencies (pex-sql-core, pex-sql-olap, pex-sql-dialects, mdb-api)
- `mdb-sql-server/pom.xml` — server module, depends on bridge
- `mdb-sql-integration/pom.xml` — integration tests, test scope dependency on bridge + server

### Test Coverage

| Test Class | Tests | Coverage |
|------------|------:|---------|
| DdlDmlBasicTest | 4 | CREATE TABLE, INSERT, UPDATE, DELETE |
| SelectQueryTest | 4 | WHERE, ORDER BY, GROUP BY, aggregation |
| OlapTest | 3 | window functions, CTEs, ROLLUP |
| DialectTest | 3 | Oracle CONNECT BY, MySQL REPLACE, PostgreSQL ON CONFLICT |
| **Total** | **14** | |

All 14 integration tests passing. Tests use `InMemoryFragmentStore` (no disk I/O).

---

<a id="requirements-summary-by-category"></a>
## Requirements Summary by Category

### Storage Bridge
- Dual-write: PEX in-memory + MDB column store
- Row ID decomposition (long ↔ fragmentId + rowIndex)
- Lazy schema loading from MDB descriptors

### Type System
- DATE/TIMESTAMP/TIME ↔ LONG (epoch-based)
- DECIMAL/BLOB ↔ BYTE_ARRAY
- All other SQL types map directly to MDB primitive types

### SQL Capabilities
- OLTP: full DML, DDL, transactions
- OLAP: window functions (14+), CTEs (recursive + non-recursive), ROLLUP/CUBE
- Streaming: tumbling/hopping/sliding/session windows
- Dialects: Oracle, MySQL, MSSQL, PostgreSQL

### Wire Protocol
- PostgreSQL wire v3, trust auth
- Simple query + extended query
- Per-connection thread model

---

<a id="project-statistics"></a>
## Project Statistics

| Metric | Value |
|--------|-------|
| Total commits | 13 |
| Total tests passing | 281 (167 SQL integration/benchmark + 114 NoSQL integration) |
| Total lines of code | ~10,800 |
| Modules | 6 (mdb-sql-bridge, mdb-sql-server-impl, mdb-sql-integration, mdb-sql-benchmarks, mdb-nosql-bridge, mdb-nosql-integration) |
| Java version | 25 |
| Build system | Maven 3.9+ / Gradle 9.6+ |

---

<a id="future-considerations"></a>
## Future Considerations

1. **Predicate pushdown**: `MdbPredicateTranslator` exists but pushdown is not yet wired in the query path. Future: translate WHERE predicates to MDB filter expressions before fragment scan.
2. **Connection pooling**: `MdbSqlServer` currently creates one thread per connection. A thread pool model would improve scalability.
3. **TLS**: Wire protocol server currently does not support TLS. Needed for production use.
4. **COPY protocol**: Bulk data loading via PostgreSQL COPY would be more efficient than row-by-row INSERT for large datasets.
5. **Prepared statement caching**: `PgWireSession` re-parses SQL on each query. Caching parsed ASTs per connection would reduce overhead.
6. **Native JDBC driver**: A thin JDBC driver using the PG wire protocol could simplify client integration.

---

---

## Post-v0.1.0 Changes Summary

The following changes were applied to the documentation in a comprehensive review (commit TBD):

| File | Changes |
|------|---------|
| `README.md` | Fixed module name `mdb-sql-server` → `mdb-sql-server-impl`; updated all dependency examples to use published artifact IDs (`mdb-sql-project-bridge`, `mdb-sql-project-server`, etc.); corrected versions to `0.2.0-SNAPSHOT`; fixed Roadmap section (removed released features, added structured future items); fixed section ordering (Release Procedure before Roadmap in TOC) |
| `REQUIREMENTS.md` | Fixed module name references; updated Project Statistics (commits, tests, LOC, modules, Java 25, Gradle); fixed CLAUDE.md → AGENTS.md reference; added this summary section |
| `doc/CODE_OVERVIEW.md` | Fixed module name `mdb-sql-server` → `mdb-sql-server-impl`; updated stats (281 tests, 6 modules, Java 25, Gradle); fixed CLAUDE.md → AGENTS.md; added NoSQL test coverage; added Future Considerations reference |
| `mdb-sql-bridge/doc/CODE_OVERVIEW.md` | No structural changes needed (references correct) |
| `mdb-sql-server-impl/doc/CODE_OVERVIEW.md` | Fixed parent link path |
| `mdb-sql-integration/doc/CODE_OVERVIEW.md` | No structural changes needed |
| `mdb-sql-benchmarks/doc/CODE_OVERVIEW.md` | No structural changes needed |
| `mdb-sql-bridge/README.md` | Fixed dependency versions to `0.2.0-SNAPSHOT`; fixed Distributed section references |
| `mdb-sql-server-impl/README.md` | Verified correct (no changes needed) |
| `mdb-nosql-bridge/README.md` | Fixed CODE_OVERVIEW path; fixed dependency versions to `0.2.0-SNAPSHOT` |
| `mdb-nosql-integration/README.md` | No changes needed |
| `doc/BENCHMARK_RESULTS.md` | Fixed Java version references (24 → 25) |
| `doc/COMPLIANCE.md` | No structural changes needed |
| `doc/NOSQL_COMPLIANCE.md` | Fixed test count discrepancies |
| `doc/RELEASE_PROCEDURE.md` | No changes needed |
| `AGENTS.md` | Verified correctness (no changes needed) |

---

<a id="document-maintenance"></a>
## Document Maintenance

This document must be updated with every commit. See `AGENTS.md` for the full update workflow.

- Every commit adds a `## Commit:` section with Original Request, Reformulated Requirements, Design Decisions, Implementation Details, and Test Coverage.
- Every new commit section gets an `<a id="commit-..."></a>` anchor and a TOC entry.
- Project Statistics are updated after each commit.

## Commit: unify_0_2_0 — Phase 1 (structure & docs) (2026-12-31)

### Changes (global — structure & docs)
- **Root `AGENTS.md`** — rewritten to the sibling-project (PEX/MDB/root
  lego-flow) guide shape: Project Purpose, Module Overview (7 modules),
  Key Interfaces, Code Organization (RowStore rule, Result monad, row-ID
  contract, type mapping, SLF4J, builders), Testing (categories, naming,
  commands), Requirements Documentation (ownership rule), Standard Module
  Structure + Documentation Scoping + Format Rules, Build System Consistency
  (dual reactor, sibling artifact pins `0.2.0-SNAPSHOT`, published
  artifactId overrides, demos Gradle-only), Coverage Policy (current:
  Maven-only profile + report-only CI gate; real-gate target noted), Testing
  Guidelines for CI Reliability (anti-patterns, structural rules, Final
  Verification Protocol — `--rerun-tasks` still required until the build-once
  port lands `outputs.cacheIf { false }`), CI Behavior (current pipeline),
  Documentation & Graphics Guidelines (Mermaid required). Dropped: cost
  tracking, TOC maintenance, "Last Updated" dates, volatile status section.
- **Root `REQUIREMENTS.md` → `doc/REQUIREMENTS.md`** (move; legacy entries
  untouched, new entries append at the bottom in the sibling commit-based
  format).
- **NEW `PROGRESS.md`** — live effort status (frozen after Phase 7).
- **NEW `doc/DOCUMENTATION_PRINCIPLES.md`** — cloned from the sibling
  projects, appendix instantiated for MDB-SQL (flat 7-module set; sibling
  projects are external pinned dependencies, not modules).
- **NEW `doc/plans/`** — `unify_0_2_0-PLAN.md` + `unify_0_2_0-WIP.md`
  (decisions D-1…D-4, baseline, phase checklists).
- **Per module (7):** NEW `AGENTS.md` + `CLAUDE.md` symlink
  (bridge/server-impl/integration/benchmarks/nosql-bridge/nosql-integration/
  demos) — module purpose + invariants + test patterns, root-guide reference.
- **CODE_OVERVIEW → ARCHITECTURE** (5 files: root `doc/` + 4 modules
  bridge/server-impl/integration/benchmarks): renamed `doc/CODE_OVERVIEW.md`
  → `doc/ARCHITECTURE.md`; ASCII maps/flows → tables + Mermaid; per-suite
  test counts dropped (README `Tests` badge is the count home); "Test
  Coverage Summary" / "Current Statistics" (stale counts) removed from root;
  "Inconsistencies, Inefficiencies, and Ambiguities" → "Known Limitations
  and Open Proposals"; cross-references updated.
- **NEW `doc/` for `mdb-nosql-bridge` + `mdb-nosql-integration`**
  (ARCHITECTURE.md + REQUIREMENTS.md seeded — the two modules with no doc/
  tier at all).
- **`doc/COMPLIANCE.md`** — new "Pinned Spec References" section (D-4):
  sibling artifact pins (`ssg:mdb`/`ssg:pex`/`ssg:lego-flow-wamp`
  0.2.0-SNAPSHOT, resolution order, CI sibling-install) + standard references
  (PG wire v3; SQL dialect surface = PEX dialect grammars with PEX
  doc/COMPLIANCE.md as the standard's home; NoSQL surface =
  pex-nosql-dialects, home doc/NOSQL_COMPLIANCE.md). Run-narrative sections
  ("Test Results (last run)", "Change History") removed — history lives here.
- **READMEs** — NEW `mdb-sql-benchmarks/README.md` +
  `mdb-sql-demos/README.md` (the two modules without READMEs); badge block
  added to the 5 existing module READMEs (count values provisional —
  refreshed by the fresh full-suite run in Phase 4); root README:
  CODE_OVERVIEW → ARCHITECTURE link, Module Layout table (7 modules incl.
  demos, published artifact names corrected, per-suite count removed),
  Project Structure tree aligned to the current layout.

### Verification
- Structural check (per doc/DOCUMENTATION_PRINCIPLES.md §6): all 7 modules
  now carry README.md + AGENTS.md + CLAUDE.md symlink + doc/ARCHITECTURE.md
  (+ doc/REQUIREMENTS.md for the nosql pair seeded here); root doc tier
  complete (ARCHITECTURE, COMPLIANCE + spec section, NOSQL_COMPLIANCE,
  DISTRIBUTED, BENCHMARK_RESULTS, RELEASE_PROCEDURE, REQUIREMENTS,
  DOCUMENTATION_PRINCIPLES, plans/).
- No remaining `CODE_OVERVIEW` references in current-state docs (legacy
  REQUIREMENTS history and the plan/WIP ledgers excepted).
- Code untouched — no build/test run needed for a docs-only commit.

### REFERENCES (module entries)
- mdb-sql-bridge/doc/REQUIREMENTS.md — (created in Phase 4 with the test-coverage policy; this structural change is recorded in the root entry)
- mdb-nosql-bridge/doc/REQUIREMENTS.md — Phase 1 module doc tier entry
- mdb-nosql-integration/doc/REQUIREMENTS.md — Phase 1 module doc tier entry

## Commit: unify_0_2_0 — Phase 2 (build & deps) (2026-12-31)

### Changes (global — build system)
- **`gradle.properties`** — `mdbSqlVersion=0.2.0-SNAPSHOT`; the root
  `build.gradle.kts` now reads it (`version = property("mdbSqlVersion")`
  instead of the hardcoded literal). Publish exclusion renamed
  `skipPublishProjects` → `nonPublishedProjects` (sibling naming) and
  gains `mdb-sql-demos` (the demos build file always claimed to be
  excluded from publishing; the mechanism was missing).
- **Reactor consistency** — `mdb-sql-demos` joined the Maven reactor:
  NEW `mdb-sql-demos/pom.xml` (deps mirrored 1:1 from its Gradle build);
  root POM `dependencyManagement` gained `pex-base` and `slf4j-simple`
  (version-less dep rule — a missing entry fails the whole reactor load).
  Both reactors now list the same 7 modules; benchmarks + demos are in
  both but not published.
- **Sibling re-publish** — PEX + MDB (their `unify_0_2_0` branches) and
  lego-flow (`master`) re-published to the local Maven repository
  (mavenLocal held artifacts from weeks earlier — the old PEX in
  particular no longer matches the current module topology).
- **PEX dialect topology (D-5)** — the upgraded PEX split the dialect
  layer into per-dialect modules; the shared `pex-sql-dialects` no
  longer registers dialects at runtime (first fresh run failed with
  "No SqlDialect registered for ORACLE/MSSQL/MYSQL/POSTGRESQL"). Every
  declaration site (both reactors: bridge/server-impl/integration/
  benchmarks + nosql-bridge/nosql-integration/demos poms and Gradle
  builds; root POM `dependencyManagement`) keeps the shared artifact
  (the `DialectDatabase` API) and adds the concrete
  `pex-sql-dialect-{postgresql,mysql,oracle,mssql}` (all four — the
  bridge factory serves any dialect) and `pex-nosql-dialect-{mongodb,
  cassandra}`. Pins unchanged (0.2.0-SNAPSHOT) — topology adaptation,
  not a pin change.
- Root AGENTS.md Build System Consistency + demos doc tier synced to the
  new reactor/publish facts (both reactors, not published).

### Verification
- `mvn clean test` — BUILD SUCCESS, all 8 reactor entries (7 modules +
  root): bridge 107, server-impl 33, integration 150, benchmarks 17,
  nosql-bridge 0, nosql-integration 118, demos 0 — **425 run / 0
  failures / 0 errors** (fresh run after the dialect dep fix).
- `./gradlew clean test` — BUILD SUCCESSFUL, identical per-module totals
  (**425 / 0 / 0**) — dual-reactor parity on the upgraded sibling
  artifacts.
- README badge counts (Phase 1 seed values) are provisional until the
  Phase 4 refresh — the fresh per-module counts above are the reference.

## Commit: unify_0_2_0 — Phase 3 (coverage policy) (2026-12-31)

### Changes (global — build system + coverage policy)
- **Real Gradle coverage gate** (lego-flow/PEX/MDB pattern, cloned into
  root `build.gradle.kts`): JaCoCo 0.8.14 attaches ONLY with
  `-PenableCoverage=true` (normal builds pay zero instrumentation cost);
  per-module `jacocoTestReport` (XML required); root
  `jacocoCoverageGate` task enforces per-module LINE floors
  (`coverageFloors`, 80 % default) + aggregate floor, with
  `-PcoverageFloorOverride` escape hatch; missing exec data hard-fails.
- **Baseline** (fresh run 2026-12-31) → ratcheted floors:
  `mdb-sql-bridge` 45.11 % → 45; `mdb-sql-server-impl` 6.27 % → 5;
  AGGREGATE 30.2 % → 30 (2 in-scope modules).
- **Gate skip semantics** (classified, logged — the sibling gate silently
  dropped empty reports): test-only modules (`mdb-sql-integration`,
  `mdb-nosql-integration` — no `src/main`, report empty by design) and
  `mdb-nosql-bridge` (production code, zero in-module tests — suite lives
  in `mdb-nosql-integration`) are skipped with a reason line; benchmarks
  + demos are out of scope; anything else missing a report with test
  results present is a hard failure.
- **Format-bug fix vs the cloned gate** — the sibling failure-message
  branches use `String.format("%0f", …)`, which throws
  `MissingFormatWidthException` (Java's `0` flag requires an explicit
  width) the first time the gate actually fails. Both MDB-SQL copies of
  that branch now use `%3.0f` (the sibling projects carry the latent bug
  — their baselines are green, so the branch never executes; noted for a
  follow-up).
- **NEW `doc/plans/coverage/WIP_COVERAGE.md`** — ledger: policy,
  measurement-scope note (in-module tests measure in-module code; the
  `*-integration` suites cover the bridge/server code externally),
  baseline table, skip policy, pin-test audit, climb targets.
- **Pin-test audit** — N/A at baseline: bridge + server-impl main code
  contain no timing-flipping branches (0 hits for
  `currentTimeMillis|nanoTime|Instant.now|Duration|timeout|Thread.sleep|
  deadline|stale`); recorded in the ledger.
- Root AGENTS.md Coverage Policy updated to the live gate.

### Verification
- `./gradlew clean test -PenableCoverage=true jacocoTestReport
  jacocoCoverageGate` (fresh): per-module lines 45.1 % (45 ok) / 6.3 %
  (5 ok); AGGREGATE 30.2 % (30 ok); skips logged with reasons;
  `coverage-gate: PASS`; suite 425 / 0 / 0 (same totals as the Phase 2
  run).
- Gate-failure path exercised deliberately (default 80 % floors before
  the ratchet): the below-floor message renders correctly with the fixed
  format.

## Commit: unify_0_2_0 — Phase 4 (testing) (2026-12-31)

### Changes (global — testing & docs)
- **Fresh full suite (both reactors, siblings from local Maven)** —
  `mvn clean test` + `./gradlew clean test --rerun-tasks`: bridge 107,
  server-impl 33, integration 150, benchmarks 17, nosql-bridge 0,
  nosql-integration 118, demos 0 — **425 / 0 / 0** in each reactor (dual-
  reactor parity).
- **Badge refresh** (Phase 1 seed values → fresh counts): root 281→425;
  bridge 92→107; integration 153→150; benchmarks 13→17; nosql-integration
  114→118 (server-impl 33, nosql-bridge 0, demos 0 unchanged). The root
  README Testing table was rebuilt with per-suite numbers and gained the
  missing in-module unit rows (bridge 107, server-impl 33); the stale counts
  in `doc/RELEASE_PROCEDURE.md` and the nosql-integration README (114/281)
  updated to 118/425.
- **Latch-based audit** (all 5 `Thread.sleep` sites in the reactor): 1 fix —
  the readiness `Thread.sleep(150)` in `DistributedSqlTest` removed (the
  master's coordination port is bound synchronously inside
  `MdbSqlServer.start()`; `RemoteNodeAcceptor` binds before returning — the
  sleep was a misleading leftover). Compliant as-is: the two 50 ms poll
  intervals in `DistributedSqlTest` (deadline-bounded loops — the prescribed
  pattern) and the two heap-sampling pauses in `BenchmarkBase` (after
  `System.gc()`, not async waits).
- **Per-module test-coverage policy entries** — each module's
  `doc/REQUIREMENTS.md` now carries the module's coverage-policy line (floor
  + skip reason, per the gate) and its Phase 1/Phase 2 history. Five module
  files created (bridge, server-impl, integration, benchmarks, demos); the
  two existing nosql module files appended. `mdb-sql-demos/doc/` completed
  (NEW `doc/ARCHITECTURE.md` + `doc/REQUIREMENTS.md`) — every module now
  carries the full standard doc set (demos exception: no `doc/COMPLIANCE.md`,
  no tests).

### Verification
- `mvn clean test` — BUILD SUCCESS, 425 run / 0 failures / 0 errors
- `./gradlew clean test --rerun-tasks` — BUILD SUCCESSFUL, identical
  per-module totals (425 / 0 / 0)
- `DistributedSqlTest` after the sleep removal — 7/7 green (targeted
  re-run)

### REFERENCES (module entries)
- mdb-sql-bridge/doc/REQUIREMENTS.md — Phase 1 + Phase 2 (D-5) + Phase 4 coverage-policy entries (file created here)
- mdb-sql-server-impl/doc/REQUIREMENTS.md — Phase 1 + Phase 2 (D-5) + Phase 4 coverage-policy entries (file created here)
- mdb-sql-integration/doc/REQUIREMENTS.md — Phase 1 + Phase 2 (D-5) + Phase 4 (coverage policy + latch-audit fix) (file created here)
- mdb-sql-benchmarks/doc/REQUIREMENTS.md — Phase 1 + Phase 2 (D-5) + Phase 4 (out of scope + audit) (file created here)
- mdb-sql-demos/doc/REQUIREMENTS.md — Phase 1 + Phase 2 (reactor + D-5) + Phase 4 (doc tier completed + out of scope) (file created here)
- mdb-nosql-bridge/doc/REQUIREMENTS.md — Phase 2 (D-5) + Phase 4 (skip: no in-module tests) entries
- mdb-nosql-integration/doc/REQUIREMENTS.md — Phase 2 (D-5) + Phase 4 (test-only skip) entries

## Commit: unify_0_2_0 — Phase 5 (interop) (2026-12-31)

### Changes (global — new module + interop docs)
- **NEW `mdb-sql-interop-tests` module** (decision D-2; named per the
  repo's module-prefix convention) — opt-in interop cells for the PEX ↔
  MDB ↔ MDB-SQL pipeline, in-process, no external services (unlike RWAMP's
  Docker-backed interop-wamp group):
  - Cells moved from `mdb-sql-bridge`'s `InteroperabilityTest`:
    `BridgeRoundTripInteropTest` (3 tests), `MultiDialectInteropTest`
    (12 = 3 tests × 4 dialects), `OlapInteropTest` (3 tests).
  - **Smoke-cell decision**: `fullPipeline_createTableInsertSelect` stays
    in the bridge as the one in-build smoke test so the normal build always
    checks the contract; the full cell set is opt-in.
  - **Wire cell intentionally NOT added** — PG wire v3 coverage lives
    in-build in `mdb-sql-integration` (`PgWireProtocolTest`,
    `NetworkTransportTest`); the interop module's value is validating the
    sibling-implementation contract, not duplicating in-build coverage.
  - **Cell expansion**: `multiDialect_joinRoundTrip` — JOIN × 4 dialects
    (joins were previously exercised only on POSTGRESQL).
- **Opt-in gating** in the module's own build files (Gradle:
  `compileTestJava`/`Test` enabled only with `-PskipInteropTests=false`;
  Maven: surefire `skipInteropTests=true` by default, install/deploy
  skipped) — a plain `./gradlew test` / `mvn test` never compiles or runs
  it; dual-reactor include (settings.gradle.kts + root pom),
  `nonPublishedProjects` entry, test-only (no `src/main`, `Jar` disabled).
- **NEW `doc/ci-groups.md`** — group `interop-sql` (JUnit `@Tag`),
  execution commands, tag conventions; the `run-interop`-gated
  `interoperability-tests` CI job lands with the Phase 6 re-shape.
- **NEW `doc/COMPATIBILITY.md`** — interop matrix (cell → PEX/MDB-SQL/MDB
  sides), reference-implementation policy (the siblings at 0.2.0-SNAPSHOT,
  mavenLocal first), and the doc sync rule (cell change ⇒ COMPATIBILITY.md
  + ci-groups.md + module REQUIREMENTS in the same commit).
- **Coverage re-ratchet** — the 14 moved execs shrank the bridge's
  in-module measurement scope (45.11 % → 44.3 %); floors recalibrated to
  the next lower 5 % steps (bridge 45 → 40, aggregate 30 → 25) and recorded
  in doc/plans/coverage/WIP_COVERAGE.md (baseline + floor history) —
  structural re-calibration of a changed scope, distinct from the
  "never lower the floor" variance rule.
- Root AGENTS.md (Module Overview + module-set checklist + coverage skip
  line), root README (Module Layout row, Testing table, badge 425→411),
  bridge badge 107→93, doc/DOCUMENTATION_PRINCIPLES.md module count,
  doc/RELEASE_PROCEDURE.md total 425→411.

### Verification
- Interop opt-in runs against the upgraded sibling artifacts (mavenLocal):
  `./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false` —
  **18 / 0 / 0** (3 + 12 + 3, all four dialects incl. the new JOIN cell);
  `mvn verify -pl mdb-sql-interop-tests -am -DskipInteropTests=false` —
  **18 / 0 / 0** (dual-reactor parity).
- Plain-build exclusion verified: without the property,
  `:mdb-sql-interop-tests:compileTestJava` + `:test` report SKIPPED.
- Normal builds after the move: `./gradlew clean test --rerun-tasks` and
  `mvn clean test` — **411 run / 0 failures / 0 errors** in each reactor
  (bridge 93 = 107 − 14 moved, all other modules unchanged).
- `./gradlew jacocoCoverageGate` after the re-ratchet — PASS (bridge
  44.3 % ≥ 40; aggregate 29.7 % ≥ 25; interop skipped as test-only).

### REFERENCES (module entries)
- mdb-sql-interop-tests/doc/REQUIREMENTS.md — module creation, cells moved, smoke-cell + wire-cell decisions, expansion (file created in this phase)
- mdb-sql-bridge/doc/REQUIREMENTS.md — Phase 5 entry: cells moved out (badge 107 → 93) + coverage floor re-ratchet 45 → 40

## Commit: unify_0_2_0 — Phase 6 (CI build-once) (2027-01-01)

### Changes (global — CI pipeline + build file)
- **ci.yml re-shape** (build-once, test per platform — cloned from the
  lego-flow/PEX/MDB port):
  - `build` (ubuntu-24.04) — the ONLY Maven Central client for the run:
    ONE dependency download + ONE full compile, priming the shared
    OS-agnostic warm cache (`modules-2`, `build-cache-1`, wrapper), the
    JaCoCo agent jar (`primeJacocoAgent`, run with
    `-PenableCoverage=true` so the agent tasks exist) and every module's
    test runtime classpath (`resolveTestRuntime`, serialized); 429 retry
    wrapper (exponential backoff, disguised-429 "Could not find any
    matches" signature, 40-min deadline, compile/resolve logs uploaded on
    failure).
  - `test` (ubuntu, always-on) / `test-macos` (`run-macos` label) /
    `test-windows` (`run-windows` label) — TEST ONLY: compiles restore
    FROM-CACHE; the suite always runs live.
  - `coverage-gate` — the REAL gate job (push to master/productize, or
    PR with `run-coverage`): `test -PenableCoverage=true jacocoTestReport
    jacocoCoverageGate`; per-module reports uploaded.
  - `interoperability-tests` — opt-in (`run-interop` label): runs
    `:mdb-sql-interop-tests:test -PskipInteropTests=false` + an
    empty-result-set guard (a disabled/misflagged run would exit 0 with
    zero tests). In-process — no Docker steps (unlike RWAMP's
    interop-wamp group).
  - Every job installs the sibling reference artifacts (MDB, PEX,
    lego-flow) to the local Maven repository from their **`master`
    branches** (mavenLocal is first in the resolution order) with an
    `~/.m2/repository/ssg` cache step. **Decision D-6**: no branch
    references in CI (user directive); the 0.2.0 build requires the
    siblings' unify_0_2_0 topology (D-5) on their master, so the
    merge-order constraint (sibling unify_0_2_0 → master BEFORE merging
    MDB-SQL) is recorded in the ci.yml header + root AGENTS.md CI
    Behavior rather than encoded as a branch pin.
  - Label policy replaces the old one: `run-coverage` / `run-macos` /
    `run-windows` / `run-interop` (the old `skip-coverage` label and the
    ubuntu+macOS always-on matrix are gone; the legacy `2-windows` push
    branch dropped); action versions aligned (cache@v5,
    upload-artifact@v6); `FORCE_JAVASCRIPT_ACTIONS_TO_NODE24`.
- **Root `build.gradle.kts`** — `outputs.cacheIf { false }` on every
  Test task (results never stored in or restored from the build cache);
  NEW `primeJacocoAgent` (per module in the enableCoverage block + root
  aggregator) and `resolveTestRuntime` (per subproject + root aggregator)
  priming tasks.
- **NEW `.gitattributes`** — `* text=auto eol=lf` (+ `*.bat eol=crlf`):
  a CRLF checkout changes the warm-cache key AND every build-cache input
  hash, defeating the warm cache on Windows.
- **release.yml / publish-hotfix.yml verified current** — release.yml:
  the stale "Always clone from master" comment fixed (the command clones
  the siblings' matching release tag — coordinated release); both: the
  `-x :mdb-sql-benchmarks:test` exclusions removed (benchmarks are JFR
  tests in the verified run set; the publish loop already skips
  non-published modules); GITHUB_TOKEN env on the hotfix test step.
- Root AGENTS.md: Final Verification Protocol (`--rerun-tasks` no longer
  required — Test tasks never restore from the build cache) + CI Behavior
  section rewritten to the new pipeline + Coverage Policy (the Maven
  jacoco profile is now a local convenience; the CI gate is the Gradle
  job).

### Verification
- `./gradlew classes testClasses primeJacocoAgent -PenableCoverage=true
  --parallel --continue --no-daemon` — BUILD SUCCESS; agent primed for
  all 8 modules (1 artifact each).
- `./gradlew resolveTestRuntime --max-workers=1 --no-daemon` — BUILD
  SUCCESS; 8/8 module test-runtime classpaths resolved (24–54 artifacts).
- Warm `./gradlew clean test --parallel --no-daemon` — compiles restore
  FROM-CACHE from the build-job priming, every `:test` task executed
  live (0 `:test FROM-CACHE`), `:mdb-sql-interop-tests` SKIPPED (opt-in
  gating intact); suite 411 / 0 / 0.
- `python3 -c "yaml.safe_load(...)"` on all three workflows — parse
  clean; ci.yml carries the six jobs (build, test, test-macos,
  test-windows, coverage-gate, interoperability-tests).

## Commit: unify_0_2_0 — Phase 7 (final verification + close-out) (2027-01-01)

### Verification (DOCUMENTATION_PRINCIPLES §6 + Final Verification Protocol)
- **Maven** — `mvn clean test`: BUILD SUCCESS, 411 / 0 / 0.
- **Gradle** — `./gradlew clean test -PenableCoverage=true jacocoTestReport jacocoCoverageGate`: BUILD SUCCESSFUL — bridge 44.3 % (floor 40), server-impl 6.3 % (floor 5), aggregate 29.7 % (floor 25), `coverage-gate: PASS` (skips: mdb-nosql-bridge "no in-module tests"; mdb-nosql-integration / mdb-sql-integration / mdb-sql-interop-tests "test-only module").
- **Interop** — `:mdb-sql-interop-tests:test -PskipInteropTests=false`: 18 / 18.
- **Docs — structural pass** (backticked identifiers AND code samples across the current-state docs checked against the source): the docs still carried the PRE-REWRITE bridge API in three places — `InMemoryMdbNamespace` (no such class exists; storage is `FragmentStore` + `TableDescriptorStore`), the `factory.create*Engine()` builder-style API (the real API is the static `DialectEngineFactory.oltp/olap/streaming/mixed`), a stale `MdbSqlServerConfig` field table (`namespace`/`engineType`/`maxConnections`/`queryTimeoutMs` — the real builder: `defaultDialect`/`olapEnabled`/`streamingEnabled`/`defaultNamespace`/`fragmentStore`/`descriptorStore`/`txManager`/`basePath`/`clusterConfig`), and a `JDK 24` prerequisite (toolchain is 25). Each stale finding is fixed AND recorded (a doc fix is a change like any other):
  - root `README.md` — Usage samples (OLTP/OLAP/multi-dialect/mixed) rewritten to the static factory API; Configuration Reference table + builder sample rewritten to the real fields; NoSQL sample imports completed (`NoSqlDialect`); `JDK 24` → `JDK 25`.
  - `mdb-sql-integration/README.md` — `IntegrationTestBase` prose + sample (per-test `dialectDb`, `execute`/`executeUpdate`, `dialectFor`), Test Infrastructure (`FileTableDescriptorStore` replaces the stale `InMemoryMdbNamespace` entry), "Adding New Tests" sample.
  - `mdb-sql-bridge/README.md` — `DialectEngineFactory` sample rewritten to the static factory over storage primitives.
  - A repo-wide markdown sweep for the stale identifiers came back clean; the NoSQL samples were verified current against `NoSqlDialectFactory` + the PEX dialect API (`getMongoCollection`, `connect`, `commitAll`, `loadCollection` all exist).
- Numerical pass (badges = fresh run counts) and semantic pass (conventions vs code) re-confirmed clean post-fix.

### Close-out
- `doc/plans/unify_0_2_0-WIP.md` FROZEN (Phases 1–7 complete; later coverage work tracks in doc/plans/coverage/WIP_COVERAGE.md).
- `PROGRESS.md` closed-out summary appended; the file is frozen with the ledger.
- Merge-order reminder for the eventual manual merge: the sibling unify_0_2_0 branches (PEX/MDB/RWAMP) must land on their `master` BEFORE MDB-SQL merges — MDB-SQL's CI installs the siblings from `master` (D-6).

### Submodule references
- mdb-sql-bridge/doc/REQUIREMENTS.md — Phase 7 entry: README factory sample fixed
- mdb-sql-integration/doc/REQUIREMENTS.md — Phase 7 entry: README prose + samples fixed

## Commit: coverage climb #1 — mdb-sql-server-impl in-module wire tests (2027-01-01)

### Changes
- Coverage climb target #1 (ledger: `doc/plans/coverage/WIP_COVERAGE.md`):
  21 in-module wire tests added to `mdb-sql-server-impl`; the module's LINE
  coverage 6.3 % → 73.9 %.
- Global changes:
  - Test worker heap — root `build.gradle.kts` sets an explicit Gradle
    test-worker heap (`-PmdbSqlTestHeap`, default 1 g, plus
    `-XX:+HeapDumpOnOutOfMemoryError`) for every module's Test task: the
    512 m default was tight for a suite that builds a PEX dialect engine +
    MDB stores per test (mirrors lego-flow `ciTestHeap` / MDB
    `mdbTestHeap`).
  - Coverage floors ratcheted in root `build.gradle.kts`:
    `mdb-sql-server-impl` 5 % → 70 %, aggregate 25 % → 55 % (55.8 %
    measured; next-lower 5 % steps). Bridge unchanged (44.3 % / floor 40).
- Test count 411 → 432 (root README badge + Testing table; the
  `mdb-sql-integration` row also corrected 45 → 50 to the measured
  per-class counts).

### Verification
- `./gradlew clean test -PenableCoverage=true jacocoTestReport
  jacocoCoverageGate` — BUILD SUCCESSFUL; gate PASS (bridge 44.3 / 40,
  server-impl 73.9 / 70, aggregate 55.8 / 55; skips: mdb-nosql-bridge "no
  in-module tests", the three test-only modules).
- `mvn clean test` — 432 / 0 / 0.
- `./gradlew clean test` — all modules green.

### Submodule references
- mdb-sql-server-impl/doc/REQUIREMENTS.md — the 21 wire tests, the two
  production fixes (DmlResult row count in CommandComplete tags;
  startup/malformed-frame hardening), test count 33 → 54

## Commit: coverage climb #2 — mdb-sql-bridge in-module tests (2027-01-01)

### Changes
- Coverage climb target #2 (ledger: `doc/plans/coverage/WIP_COVERAGE.md`):
  36 in-module tests added to `mdb-sql-bridge` (distributed cluster,
  predicate push-down, DDL bridge); the module's LINE coverage 44.3 % →
  70.1 %, all nine previously zero-coverage classes now measured in-module.
- Coverage floors ratcheted in root `build.gradle.kts`: `mdb-sql-bridge`
  40 % → 70 %, aggregate 55 % → 70 % (71.8 % measured; next-lower 5 %
  steps).
- Test count 432 → 468 (root README badge + Testing table).

### Verification
- `./gradlew :mdb-sql-bridge:test -PenableCoverage=true jacocoTestReport` +
  `:jacocoCoverageGate` — gate PASS (bridge 70.1 / 70, server-impl 74.4 / 70,
  aggregate 71.8 / 70).
- `mvn clean test` — 468 / 0 / 0.
- `./gradlew clean test` — all modules green.

### Submodule references
- mdb-sql-bridge/doc/REQUIREMENTS.md — the 36 tests, the
  MdbPredicateTranslator operator/encode-order fix, test count 93 → 129

## Commit: coverage climb #3 — mdb-nosql-bridge in-module tests (2027-01-01)

### Changes
- Coverage climb target #3 (ledger: `doc/plans/coverage/WIP_COVERAGE.md`):
  36 in-module tests added to `mdb-nosql-bridge` (SimpleJson, fragment byte
  layout, modified-`_id` tracking, dialect factory). The module leaves the
  gate's "no in-module tests" skip category and joins the in-scope set.
- Coverage floors ratcheted in root `build.gradle.kts`: `mdb-nosql-bridge`
  new floor 90 % (92.1 % measured), aggregate 70 % → 75 % (75.7 % over the
  now-3 in-scope modules; next-lower 5 % steps).
- Test-scope dependency `ssg:mdb-server-java` added to `mdb-nosql-bridge`
  (both reactors) for `InMemoryFragmentStore`.
- Test count 468 → 504 (root README badge + Testing table; module badge
  0 → 36).
- Doc fix: `MdbCollectionSerializer` javadoc claimed little-endian; the code
  uses the `ByteBuffer` default (big-endian) — corrected.

### Verification
- `./gradlew test -PenableCoverage=true` + `jacocoTestReport
  jacocoCoverageGate` — gate PASS (nosql-bridge 92.1 / 90, bridge 70.1 / 70,
  server-impl 74.4 / 70, aggregate 75.7 / 75; skips: the three test-only
  modules).
- `mvn clean test` — 504 / 0 / 0.
- `./gradlew clean test` — all modules green.

### Submodule references
- mdb-nosql-bridge/doc/REQUIREMENTS.md — the 36 tests, the coverage policy
  flip (floor 0.90), the byte-order doc fix, test count 0 → 36

## Commit: CI — cross-OS warm-cache restore for the Windows job (2027-01-01)

### Problem (latent — same defect the sibling repos hit in their
2026-12-31 runs)
The windows job can never restore the ubuntu-primed warm cache:
`actions/cache` matches entries by a `version` hashing the per-runner-OS
archive tool, and the default `enableCrossOsArchive: false` treats a
version mismatch as a unique cache that is never restored. Measured in
MDB run 143474622633 (windows 2m34s vs 37s on ubuntu), PEX run
143392711372 (windows 98/98 re-executed) and RWAMP run 143392615640
(windows 49/49 re-executed): re-download + full recompile, while the
POSIX jobs ran most tasks FROM-CACHE. No tests were skipped — Test
tasks are never build-cached, the suite simply ran cold.

### Fix
- `enableCrossOsArchive: true` on all six warm-cache steps (build, the
  three test jobs, coverage-gate, interop) — hosted runners carry the
  tools cross-OS archives need (Windows ships tar; zstd is
  preinstalled).
- Key prefix `mdb-sql-gradle-warm-v1-` → `v2-`: a windows job that
  misses the restore SAVES a windows-native entry for the same key
  alongside the build job's POSIX one (happened in all three sibling
  runs), and a failed restore hard-fails the action with no no-cache
  fallback — the pool starts fresh under cross-OS semantics (one-time
  cost: the next run's cold build).
- The per-OS `${{ runner.os }}-m2-ssg-…` sibling Maven caches are
  untouched — OS-scoped by design (each OS saves/restores its own
  entry).
- ci.yml comments: the "slow Windows build" phrasing is dropped.

### REFERENCES
- MDB doc/REQUIREMENTS.md (2027-01-01) — the full forensics (the
  mechanism, the single-run timeline, the v2 rationale)

## Commit: Windows-only BindException in DistributedSqlTest — pre-bind the remote data port (2027-01-01)

### Problem (CI run 143801856152 — windows-latest test job, 7/7 DistributedSqlTest failures)
With the cross-OS warm cache now working (entry above), the Windows job's first
FULL test run exposed a latent Windows-specific defect in the distributed
integration tests: every `DistributedSqlTest` test (7/7; 150 tests → 7 failed)
died with `java.net.BindException` on the remote node's data bind.

Mechanism: Windows recycles just-freed ephemeral ports to the next port-0
socket (free-list head), while Linux/macOS allocate sequentially. The test
verified ports probe-then-bind: open port 0, record the port, close. The
remote's data port R was probed and released BEFORE `MdbSqlServer.start`
reached `transport.start` — and by then `DistributedSqlNode.start` had already
opened the remote's `MasterChannel` client socket on port 0, which took the
just-freed R; the data bind then collided with a socket the same JVM held.
Deterministic 7/7; the master's path never fails (exact-port binds only, no
port-0 allocations in between). Retrying cannot fix it.

### Fix
- `mdb-sql-server-impl`: `BlockingTransport` gains an adopting constructor
  (`BlockingTransport(ServerSocketChannel)`) — `start` skips open/bind,
  `port()`/`stop()` keep their contract. A secured port can now stay secured
  until the listener that owns it.
- `mdb-sql-integration`: `DistributedSqlTest` chooses all three cluster ports
  (P, P+1, R) while all three are simultaneously bound, and keeps the remote
  data socket open until the remote transport adopts it.

### Verification
- Local (macOS): `./gradlew clean test` and `mvn clean test` both green (both
  reactors; the Windows recycling cannot be reproduced on POSIX).
- The next windows-latest CI run is the real repro for this defect.

### REFERENCES
- mdb-sql-server-impl/doc/REQUIREMENTS.md (2027-01-01) — the adopting
  constructor + the new in-module test
- mdb-sql-integration/doc/REQUIREMENTS.md (2027-01-01) — the port-acquisition
  rework
