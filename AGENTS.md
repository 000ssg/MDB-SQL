# MDB-SQL Development Guide

This document describes the development practices, patterns, and conventions used in the MDB-SQL project.

## Project Overview

**MDB-SQL** is a multi-module Java project (`groupId=ssg`, version `0.2.0-SNAPSHOT`) that bridges MDB (a columnar Java/C++ database engine) with PEX-SQL (an in-memory SQL engine with dialects and OLAP support). It enables PostgreSQL wire-protocol SQL access to MDB-backed data, with support for OLTP, OLAP, streaming, and multi-dialect SQL. Both **Maven** and **Gradle** build systems are supported.

## Module Layout

```
MDB-SQL/
├── pom.xml                        (Maven parent POM)
├── build.gradle.kts               (Gradle root build)
├── settings.gradle.kts            (Gradle module declarations)
├── gradle.properties              (Gradle version pins)
├── gradlew                        (Gradle wrapper)
├── doc/
│   └── MDB_SQL.plan               (design plan document)
├── mdb-sql-bridge/                (core bridge: TrackingTable, MdbBackedSchema, engine factory)
│   └── src/main/java/ssg/mdb/sql/bridge/
│       ├── TrackingTable.java         (PEX Table subclass that mirrors mutations to MDB)
│       ├── MdbBackedSchema.java       (PEX Schema subclass backed by MDB namespace)
│       ├── MdbSqlDatabase.java        (InMemoryDatabase subclass with MDB-backed schema)
│       ├── MdbDialectDatabase.java    (MdbSqlDatabase + DialectDatabase wrapper)
│       ├── OlapMdbDatabase.java       (MdbSqlDatabase + OlapDatabase wrapper)
│       ├── StreamingMdbDatabase.java  (MdbSqlDatabase + StreamSimulator wrapper)
│       ├── MdbEngineSet.java          (holder for all engines sharing one storage)
│       ├── DialectEngineFactory.java  (factory: core/oltp/olap/streaming/mixed engines)
│       ├── SqlTypeConversions.java    (DATE/TIMESTAMP/TIME <-> LONG conversions)
│       ├── MdbSchemaAdapter.java      (converts between MDB descriptors and PEX columns)
│       ├── MdbDdlBridge.java          (DDL operations: CREATE/DROP TABLE via MDB)
│       ├── MdbPredicateTranslator.java (SQL WHERE predicates to MDB filter expressions)
│       ├── SqlTransaction.java        (transaction state management)
│       ├── DistributedSqlNode.java    (cluster coordination: MASTER starts acceptor, REMOTE connects channel)
│       ├── DistributedSqlTransactionManager.java (translates RemoteCommitException → MdbException)
│       ├── TxAwareRemoteFragmentStore.java (remote store: auto-commit delta push to master)
│       ├── AutoMaterializingFragmentStore.java (master store: materializes deltas into _live after commit)
│       ├── RemoteTransactionManager.java (explicit-tx commit via commitDelta for remote nodes)
│       └── RemoteAutoCommitRowStore.java (RowStore decorator for per-row auto-commit on remote)
├── mdb-sql-server/                (PostgreSQL wire protocol v3 server)
│   └── src/main/java/ssg/mdb/sql/server/
│       ├── MdbSqlServer.java          (TCP listener, manages sessions)
│       ├── PgWireSession.java         (per-connection PG wire protocol handler)
│       ├── MdbSqlServerConfig.java    (configuration record with builder)
│       └── PgTypeMapper.java          (MDB ColumnType -> PostgreSQL OID mapping)
├── mdb-sql-integration/           (integration tests)
│   └── src/test/java/ssg/mdb/sql/integration/
│       ├── IntegrationTestBase.java
│       ├── DdlDmlBasicTest.java
│       ├── SelectQueryTest.java
│       ├── OlapTest.java
│       └── DialectTest.java
├── mdb-nosql-bridge/              (MDB-backed NoSQL engine — mirrors pex-nosql onto MDB storage)
│   └── src/main/java/ssg/mdb/nosql/bridge/
│       ├── MdbNoSqlDatabase.java      (top-level NoSQL DB: in-memory engine + MDB fragment persistence)
│       ├── TrackingNoSqlCollection.java (tracks modified _ids for partial-fragment analysis)
│       ├── MdbCollectionSerializer.java (serialize/deserialize List<Document> to/from binary)
│       ├── SimpleJson.java             (minimal JSON parser/serializer, no external deps)
│       └── NoSqlDialectFactory.java    (factory: createMongoDb(), createCassandra(), createDatabase())
└── mdb-nosql-integration/         (NoSQL integration tests: 114 tests)
    └── src/test/java/ssg/mdb/nosql/integration/
        ├── MongoDbIntegrationTest.java      (26 tests: CRUD, operators, aggregation, persistence)
        ├── CassandraIntegrationTest.java    (20 tests: DDL, DML, SELECT, prepared, batch)
        ├── NoSqlDialectComplianceTest.java  (42 tests: compliance across both dialects)
        ├── NoSqlPersistenceTest.java        (17 tests: serializer, tracking, commitAll, reload)
        └── NoSqlBenchmarkIntegrationTest.java (9 tests: throughput, timing)
```

## NoSQL Module Notes

The `mdb-nosql-bridge` and `mdb-nosql-integration` modules follow the same patterns as their SQL counterparts:

- **`NoSqlDialectFactory`** is the public API — do not instantiate `MdbNoSqlDatabase` directly (mirrors `DialectEngineFactory`)
- **`TrackingNoSqlCollection`** tracks modified document `_id`s for partial-fragment analysis (mirrors `TrackingTable`)
- **`SimpleJson`** is the single JSON serializer — do not add external JSON libraries
- **All tests use `InMemoryFragmentStore`** — volatile in-memory MDB storage, no filesystem setup
- **Test count**: 167 SQL tests + 114 NoSQL tests = 281 total

---

## Development Practices

### 1. Requirements Documentation

**Primary Rule:** All requirements, design decisions, and their evolution MUST be tracked in `REQUIREMENTS.md`.

#### When Adding Features:
1. **Document Original Request**: Add verbatim user request at the start of each commit section
2. **Reformulate Requirements**: List clear, specific technical requirements
3. **Final Design Decisions**: Document what was chosen and why
4. **Implementation Details**: List files changed, features added
5. **Test Coverage**: Document tests added and total test count

#### REQUIREMENTS.md Structure:
```markdown
## Commit: `<hash>` - <Feature Name> (Date)

### Original Request
> "verbatim user request from conversation or discussion transcript"

### Reformulated Requirements
1. Specific technical requirement
2. Another requirement
...

### Final Design Decisions
- Architectural choices with rationale
- Trade-offs considered

### Implementation Details
- Files modified/created
- Key features implemented

### Test Coverage
- New tests added
- Test categories
- Total tests passing
```

### 2. Git Commit Practices

#### Commit Message Format:
```
<Title: Brief summary (max 72 chars)>

<Detailed description of changes>

- Bullet points for key changes
- Implementation highlights
- Test additions

Co-Authored-By: AI assistant
```

#### Commit Workflow:
1. Stage changes: `git add <files>`
2. Commit with detailed message using heredoc for proper formatting
3. Always include `Co-Authored-By: AI assistant`
4. **Update REQUIREMENTS.md** with commit documentation and add one TOC entry
5. **Update README.md**: reflect any API changes, new features, updated module structure
6. **Update module-specific README.md** if the commit modified that module
7. **Update `costs/BUILD_COST_REPORT.md`** with cost data for this commit
8. **NEVER run `git push` automatically.** When commits are ready, inform the user which commits are staged locally and tell them they can push -- but do NOT run `git push` unless the user explicitly says "push" in that same message.

> **MANDATORY DOCUMENTATION RULE**: Steps 4-7 are not optional. Every commit must include
> up-to-date versions of REQUIREMENTS.md, README.md, affected module README files,
> and costs/BUILD_COST_REPORT.md.

### 3. Code Organization

#### Key Conventions:
- **No direct MDB writes outside RowStore**: All mutations to MDB must go through `RowStore` (add/remove/update row). Never use internal MDB APIs directly.
- **Result<T> Monad**: Use PEX's `Result<T>` for error handling throughout. Prefer over exceptions.
- **Row ID contract**: SQL uses single `long` row ID; MDB decomposes internally into (fragmentId, rowIndex). The bridge layer owns this decomposition.
- **Type mappings**: DATE -> LONG (epoch days), TIMESTAMP -> LONG (epoch ms), TIME -> LONG (ms since midnight), DECIMAL -> BYTE_ARRAY, BLOB -> BYTE_ARRAY. Do not add new type mappings without updating `SqlTypeConversions`.
- **Schema persistence**: MDB's JSON-backed `TableDescriptor`; `MdbBackedSchema` lazy-loads tables on first access.
- **TrackingTable mirrors mutations**: Every `addRow`, `removeRow`, `updateRow` call in `TrackingTable` must be mirrored to MDB via `RowStore`. Never skip the mirror.
- **SLF4J Logging**: Use `LoggerFactory.getLogger(ClassName.class)` throughout.
- **Builder Pattern**: Complex configuration objects (like `MdbSqlServerConfig`) use the Builder pattern.

#### Coding Conventions:
- Java 24; `--enable-preview` flags required in Maven surefire (configured in benchmarks module pom.xml); Gradle benchmarks module sets equivalent JVM args
- AssertJ for fluent assertions in tests
- JUnit 5 for test framework
- `Given / When / Then` structure within test methods

### 4. Testing Practices

Integration tests live in `mdb-sql-integration`. All tests use:
- **`InMemoryFragmentStore`** — volatile MDB storage (no disk)
- **`FileTableDescriptorStore`** (or in-memory equivalent) — for schema persistence

#### Test Categories:
1. **DDL/DML**: CREATE TABLE, INSERT, UPDATE, DELETE — `DdlDmlBasicTest`
2. **SELECT queries**: filters, joins, ORDER BY, LIMIT, aggregation — `SelectQueryTest`
3. **OLAP**: CTEs, window functions, ROLLUP/CUBE — `OlapTest`
4. **Multi-dialect**: Oracle, MySQL, PostgreSQL dialect features — `DialectTest`

#### Test Base Class:
Extend `IntegrationTestBase` which sets up the engine factory and tears down storage after each test.

#### Test Naming:
- `test<Operation><Condition>` — e.g., `testCreateTableAndInsertRow`
- `test<Feature>With<Variant>` — e.g., `testSelectWithGroupBy`

#### Build and Test Commands:
```bash
# Maven (from project root)
mvn test                                       # Run all tests
mvn test -pl mdb-sql-integration               # Run integration tests only
mvn test -pl mdb-sql-bridge                    # Run bridge unit tests

# Gradle (from project root, wrapper included)
./gradlew test                                 # Run all tests
./gradlew :mdb-sql-integration:test            # Run integration tests only
./gradlew :mdb-sql-bridge:test                 # Run bridge unit tests
./gradlew :mdb-sql-benchmarks:test             # Run benchmarks
./gradlew build -x test                        # Build without tests
```

### 5. Cost Tracking

**Primary Rule:** Every commit must update `costs/BUILD_COST_REPORT.md` with effort data.

For each commit, record:
1. Background agent tasks: token count, tool call count, wall-clock duration
2. Nature of work (code generation, bug fixes, documentation, etc.)
3. Files changed and lines added

#### BUILD_COST_REPORT.md Update Steps:
1. Add a commit section under "Background Agent Usage by Task"
2. Update the Executive Summary table
3. Update the Mermaid sequence diagram
4. Update summary tables (By Task Type, By Module, By Commit)

### 6. Architecture Notes

#### Multi-Engine Factory:
`DialectEngineFactory` creates all engine variants from a single MDB namespace. The engines share the same underlying MDB storage but expose different SQL capabilities:
- **core** — plain PEX `InMemoryDatabase` backed by MDB
- **oltp** — same as core, for transactional workloads
- **olap** — `OlapMdbDatabase` adding window functions, CTEs, ROLLUP
- **streaming** — `StreamingMdbDatabase` adding tumbling/hopping windows
- **mixed** — `MdbEngineSet` combining oltp + olap + streaming

#### Wire Protocol:
PostgreSQL wire protocol v3 (simple + extended query). Auth: trust (no password). `PgWireSession` accepts a `DataChannel` per connection and handles the full PG wire v3 handshake. `PgTypeMapper` maps MDB `ColumnType` to PostgreSQL OIDs.

#### Networking Abstraction:
`MdbSqlServer` delegates all networking to a `NetworkTransport` instance. Default: `BlockingTransport` (`ServerSocketChannel` + virtual threads). Alternative: `LegoFlowTransport` (lego-flow `ServiceContext` integration). Custom transports can be provided via `MdbSqlServer.start(config, customTransport)`. The `SocketDataChannel` adapter bridges between lego-flow's `DataChannel` interface and Java NIO `SocketChannel`.

#### DDL Bridge:
`MdbDdlBridge` intercepts CREATE TABLE and DROP TABLE from PEX and translates them into MDB `SchemaEditor` calls, then registers the table in `MdbBackedSchema`.

## Current Project Status

- **Total Commits**: 11 (MDB-SQL); underlying MDB engine updated through compliance audit (commits a84198d, 9b5a3b0, e1510bb, aebe208, 3b42fd0 in MDB repo)
- **Total Tests**: 281 passing (167 SQL + 114 NoSQL) — run `mvn test -q` to reconfirm after updating MDB dependency
- **Modules**: 6 (mdb-sql-bridge, mdb-sql-server, mdb-sql-integration, mdb-sql-benchmarks, mdb-nosql-bridge, mdb-nosql-integration)
- **Build Systems**: Maven 3.9+ and Gradle 8.14+ (wrapper at `gradlew`)
- **Java**: 24 with preview features enabled
- **Document Version**: REQUIREMENTS.md v1.0

### MDB Engine Changes Affecting This Project

The following MDB-layer changes are now available and should be factored into future SQL bridge work:

| Feature | MDB commits | Bridge impact |
|---------|-------------|---------------|
| Partial fragments (`.pfrag`) | e1510bb, aebe208, 3b42fd0 | `DeltaPushProtocol` transparently uses partial encoding when < 25% of rows modified; no bridge code change needed |
| 2PC handlers (22/23/24) | a84198d, 9b5a3b0 | `RemoteNodeAcceptor` now handles PREPARE/COMMIT/ABORT; `MasterChannel` exposes `prepareTx/commitPrepared/abortPrepared` — enables full 2PC wiring in `DistributedSqlNode` (see TODO in `doc/DISTRIBUTED.md`) |
| `CAP_PARTIAL_FRAGMENT` capability bit | 9b5a3b0 | Advertised by C++ server; Java `RemoteFragmentStore` may negotiate this bit to confirm partial support |
| `_temp` fragment filtering verified | a84198d | No change required; already filtered by `TxAwareRemoteFragmentStore` and tested |

## Quick Reference

### Adding a New Feature:
1. Implement code following conventions above
2. Add integration tests in `mdb-sql-integration`
3. **Update REQUIREMENTS.md** with commit section
4. **Update README.md** — API changes, module structure
5. **Update module README.md** — if the module's public API changed
6. **Update `costs/BUILD_COST_REPORT.md`** — add commit section, update summaries
7. **Update Tables of Contents** in README.md + REQUIREMENTS.md
8. Commit with detailed message and Co-Authored-By
9. Push when explicitly requested

### TOC Maintenance

Both `README.md` and `REQUIREMENTS.md` have a **Table of Contents** that must be kept in sync with new sections.

#### REQUIREMENTS.md TOC
Every new commit section must:
1. Have `<a id="commit-HASH"></a>` on the line immediately before its `## Commit:` heading
2. Have a corresponding entry **prepended at the top** of the "Commits (newest to oldest)" list in the TOC

#### README.md TOC
Every new `##` section must:
1. Have `<a id="short-id"></a>` on the line immediately before the heading
2. Have a corresponding entry added to the README.md Table of Contents

### Before Committing:
- [ ] All tests passing (`mvn test` or `./gradlew test`)
- [ ] Code follows conventions (no direct MDB writes outside RowStore, type mapping via SqlTypeConversions)
- [ ] **REQUIREMENTS.md** — commit section added
- [ ] **README.md** — API changes reflected, module structure accurate, test counts updated
- [ ] **Module README.md** — updated if the module was changed
- [ ] **`costs/BUILD_COST_REPORT.md`** — commit section added with tokens/tools/duration, summary tables updated

### Before Pushing:
- [ ] User explicitly requested push **in the current message**
- [ ] REQUIREMENTS.md fully updated
- [ ] All commits properly documented
- [ ] **If in doubt, do NOT push -- inform the user that commits are ready and wait**

## Contact and Context

- **Project**: MDB-SQL
- **Author**: SSG
- **Started**: June 2026
- **Primary Goal**: PostgreSQL wire-protocol SQL access to MDB-backed columnar data
- **Key Differentiator**: Full SQL (OLTP/OLAP/streaming/multi-dialect) over MDB's columnar store via PEX-SQL engine

## Notes for Future AI Sessions

1. **Always read REQUIREMENTS.md first** to understand project history and design decisions.
2. **Never write directly to MDB** — all mutations must go through `TrackingTable` and `RowStore`.
3. **Type mapping is centralized** — `SqlTypeConversions` is the single source of truth for SQL↔MDB type translation. Do not add type handling elsewhere.
4. **Schema is lazy** — `MdbBackedSchema` loads table definitions from MDB on first access. Don't assume tables are pre-loaded.
5. **Test with InMemoryFragmentStore** — integration tests use volatile in-memory MDB storage; no filesystem setup required.
6. **PostgreSQL wire protocol** — `PgWireSession` speaks PG wire v3. Do not add authentication mechanisms without updating both `PgWireSession` and `MdbSqlServerConfig`.
7. **Never push automatically** — inform the user commits are ready and wait for explicit "push" instruction.
8. **Track costs per commit** — every commit must add a section to `costs/BUILD_COST_REPORT.md`.
9. **Multi-dialect support** — `DialectEngineFactory` is the public API for creating engines. Don't bypass it.
10. **DialectDatabase wraps, not extends** — `MdbDialectDatabase` wraps both `MdbSqlDatabase` and `DialectDatabase`; the design is compositional, not inheritance-heavy.

---

**Last Updated**: 2026-06-17
**For AI assistant versions**

---

# Testing Guidelines for CI Reliability

## Anti-Patterns to Avoid

### 1. Fixed Thread.sleep() Without Latch Verification ❌
**Never use:** `Thread.sleep(N)` as the primary mechanism to wait for async operations on CI runners.

**Always use:** CountDownLatch with generous timeouts + latch verification AFTER the operation.

### 2. Insufficient Polling Timeouts ❌
**Never use:** Fixed timeouts < 5 seconds for operations involving network I/O or executor scheduling on CI runners.

**Always use:** Minimum 5 seconds for simple operations, 10 seconds for server-side processing. Poll every 50ms.

### 3. Warmup Requests for Subscription Readiness ❌
**Never use:** Extra "warmup" requests before real test operations.

**Always use:** Dedicated subscription callback or health check endpoint that signals actual readiness.

## Pre-Approved Build Commands

**Maven:**
```bash
mvn clean install
```

**Gradle (full test suite):**
```bash
./gradlew test
```

### Structural Rules

1. **Never write directly to MDB** — all mutations must go through `TrackingTable` and `RowStore`.
2. **Type mapping is centralized** — `SqlTypeConversions` is the single source of truth for SQL↔MDB type translation.
3. **Root POM groupId is ssg** — all child module dependency declarations must use this groupId.
4. **External dependency versions** — lego-flow version is now `0.2.0-SNAPSHOT` (changed from `1.0.0-SNAPSHOT` in lego-flow productize branch).

### Verification Checklist (Before Any PR)

- [ ] `mvn compile -DskipTests` succeeds
- [ ] `./gradlew test` succeeds
- [ ] lego-flow dependency version matches the current development version

### Final Verification Protocol (MUST run before reporting "verified")

**Before any PR, run BOTH build systems:**

1. **Maven:** `mvn clean test`
2. **Gradle:** `./gradlew clean test --rerun-tasks`

**NEVER report "verified" without explicitly running BOTH Maven and Gradle clean test commands.**

---

## Documentation & Graphics Guidelines

### Mermaid Graphics (REQUIRED)
Always use Mermaid diagrams instead of ASCII graphics. Use Mermaid `graph TD` or `graph LR` for architecture diagrams. Use Mermaid sequence diagrams for protocol flows.

### Documentation Update Checklist
Before committing changes that affect code structure:
1. Update README.md: module descriptions, build instructions
2. Update REQUIREMENTS.md: commit sections if code changes
3. Update module docs — if the module's public API changed
4. Update AGENTS.md: add any new structural rules or build system changes
