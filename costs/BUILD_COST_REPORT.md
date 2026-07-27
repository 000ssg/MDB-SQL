# MDB-SQL — Build Cost & Effort Report

> Generated from Claude Code session data. Token counts are from background agent
> notifications only — the orchestrating agent's own token usage is **not tracked**
> in these figures (see [Limitations](#limitations) below).

---

## Executive Summary

| Metric | Value |
|--------|-------|
| Total background agent token usage (tracked) | ~353,796 tokens |
| Total background agent tool calls | ~275 |
| Total background agent wall time | ~44 minutes |
| Total commits | 13 |
| Total files created/modified | 110+ |
| Total lines of code/docs/tests | ~13,200 |
| Total tests passing | 281 |
| Orchestrator token usage | Not tracked (see Limitations) |

---

## Task Execution Sequence

```mermaid
sequenceDiagram
    participant O as Orchestrator
    participant A1 as Agent Session 1
    participant A2 as Agent Session 2

    Note over O: Phase 1 — Design + Scaffolding
    O->>A1: Project structure, bridge classes, server, integration tests
    A1-->>O: 95,000 tokens, 65 tool uses, 480s

    Note over O: Phase 2 — Bug Fixes + Test Passage
    O->>A2: Fix 6 failing tests (PEX bugs + MDB-SQL bridge bugs)
    A2-->>O: 68,796 tokens, 50 tool uses, 324s

    Note over O: Commit 1 — Initial implementation

    Note over O: Commit 2 — Project documentation
    O->>O: CLAUDE.md, README.md, REQUIREMENTS.md, module READMEs, costs doc
    Note over O: Direct orchestrator work — no agents

    Note over O: Commit 3 — JFR benchmarks + PEX OLAP fix
    O->>O: mdb-sql-benchmarks module, BENCHMARK_RESULTS.md, OlapDatabase DDL fix
    Note over O: Direct orchestrator work — no agents
```

---

## Background Agent Usage by Task

### Commit 1: Initial Implementation

| Agent Task | Tokens | Tool Calls | Duration | Module(s) |
|------------|--------|------------|----------|-----------|
| Design + scaffolding: project structure, bridge classes (TrackingTable, MdbBackedSchema, etc.), server, integration tests | 95,000 | 65 | 480s | mdb-sql-bridge, mdb-sql-server, mdb-sql-integration |
| Bug fixes + test passage: fixed 6 failing tests (PEX API mismatches, type conversion bugs, schema loading bugs) | 68,796 | 50 | 324s | mdb-sql-bridge, mdb-sql-integration |
| **Subtotal** | **163,796** | **115** | **804s** | |

### Commit 2: Project Documentation

Direct orchestrator work — no background agents dispatched.

Files added: `CLAUDE.md`, `README.md`, `REQUIREMENTS.md`, `mdb-sql-bridge/README.md`, `mdb-sql-server/README.md`, `mdb-sql-integration/README.md`, `costs/BUILD_COST_REPORT.md`, `doc/MDB_SQL.plan` (user-provided).

### Commit 3: JFR Benchmarks + PEX OLAP Bug Fix

Direct orchestrator work — no background agents dispatched.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| `mdb-sql-benchmarks` module (pom.xml + 4 Java files) | 5 | ~700 | JFR recording, 8 benchmark tests covering OLTP/OLAP/Streaming/Dialects/Query complexity |
| `doc/BENCHMARK_RESULTS.md` | 1 | ~350 | Full benchmark report with tables, resource analysis, and recommended actions |
| PEX `OlapDatabase.java` DDL double-execution fix | 1 | — | Fixed DDL executed twice when called via OlapMdbDatabase; must also be committed to PEX |
| Documentation updates (REQUIREMENTS.md, README.md, costs) | 3 | ~80 | Per CLAUDE.md mandatory rules |

### Commit 4: Streaming Cross-Join Optimisation + Benchmark Re-run

Direct orchestrator work — no background agents dispatched.

Files changed: `QueryExecutor.java` (PEX pex-sql-core), `EngineVariantBenchmark.java`, `QueryComplexityBenchmark.java`, `doc/BENCHMARK_RESULTS.md`, `REQUIREMENTS.md`, `costs/BUILD_COST_REPORT.md`

Result: Q7 (2k×2k equi-join, LIMIT 50): 845ms/584 MB → 0ms/7.7 MB. All cross-join size restrictions removed.

### Commit 5: lego-flow Networking Integration

Background agent work — 1 session.

| Agent Task | Tokens | Tool Calls | Duration | Module(s) |
|------------|--------|------------|----------|-----------|
| NetworkTransport abstraction, BlockingTransport, LegoFlowTransport, SocketDataChannel, ConnectionHandler; refactor MdbSqlServer + PgWireSession; MinimalPgClient test helper; NetworkTransportTest (12 cases) + PgWireProtocolTest (10 cases); module README, root README, REQUIREMENTS.md, costs doc | ~95,000 | ~80 | ~900s | mdb-sql-server, mdb-sql-integration |

Files created: `NetworkTransport.java`, `ConnectionHandler.java`, `SocketDataChannel.java`, `BlockingTransport.java`, `LegoFlowTransport.java`, `MinimalPgClient.java`, `NetworkTransportTest.java`, `PgWireProtocolTest.java`, `mdb-sql-server/README.md` (rewritten).
Files modified: `MdbSqlServer.java`, `PgWireSession.java`, `pom.xml` (root + server + integration), `README.md`, `REQUIREMENTS.md`, `costs/BUILD_COST_REPORT.md`.
Tests added: 22 (12 parameterized transport + 10 protocol detail). Total tests: 44.

---

### Commit 7: Temporary Namespace (_temp) Support

Background agent work — 1 session.

| Agent Task | Tokens | Tool Calls | Duration | Module(s) |
|------------|--------|------------|----------|-----------|
| PEX parser changes (CreateTableNode, SqlParser, SqlTokenizer, MssqlParser, OracleParser); MDB-SQL bridge (MdbBackedSchema, MdbSqlDatabase temp routing, FK guard); PgWireSession cleanup; 10 integration tests + 3 benchmarks; DISTRIBUTED.md, README, REQUIREMENTS.md, CLAUDE.md, costs doc | ~95,000 | ~80 | ~900s | pex-sql-core, pex-sql-dialects, mdb-sql-bridge, mdb-sql-server, mdb-sql-integration, mdb-sql-benchmarks |

Files created: `TemporaryNamespaceTest.java`, `TempTableBenchmark.java`.
Files modified: `CreateTableNode.java`, `SqlParser.java`, `SqlTokenizer.java`, `MssqlParser.java`, `MssqlExecutor.java`, `OracleParser.java`, `MdbBackedSchema.java`, `MdbSqlDatabase.java`, `PgWireSession.java`, `doc/DISTRIBUTED.md`, `README.md`, `REQUIREMENTS.md`, `CLAUDE.md`, `costs/BUILD_COST_REPORT.md`.
Tests added: 13 (10 integration + 3 benchmarks). Total tests: 64.

---

### Commit 9: Unit Tests, Bug Fix, CODE_OVERVIEW Documentation

Direct orchestrator work — no background agents dispatched.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| Bug fix: `TrackingTable.getOrBuildIndex()` removed nullable-column restriction that caused the hash index to be silently skipped | 1 | +5/-5 | The restriction was correct by design but caused the ON CONFLICT early-out to fail when PEX reported `nullable=false` on NOT NULL columns from an older JAR |
| Unit tests: `SqlTypeConversionsTest` (42), `MdbSchemaAdapterTest` (21), `TrackingTableTest` (12), `DialectEngineFactoryTest` (8), `SqlTransactionTest` (9) | 5 | ~750 | Bridge module unit tests |
| Unit tests: `PgTypeMapperTest` (33) | 1 | ~200 | Server module unit tests |
| JUnit/AssertJ dependency added to `mdb-sql-server/pom.xml` | 1 | +8 | Required for new server unit tests |
| CODE_OVERVIEW.md files: root, bridge, server, integration, benchmarks | 5 | ~500 | Architecture documentation, design decisions, inconsistencies found |
| README.md updates at each level to reference CODE_OVERVIEW.md | 4 | +8 | Discoverability |
| costs/BUILD_COST_REPORT.md: updated test counts (75→200), commit count (8→9), this section | 1 | +20 | Per CLAUDE.md mandatory rules |

Tests added: 125 (92 bridge unit + 33 server unit). Total tests: **200**.

---

### Commit 10: Partial Fragment Support

Direct orchestrator work (Claude Sonnet 4.6) — no background agents dispatched.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| `TrackingTable.java` — `modifiedRowIds` tracking, `analysePartialFragments()`, `clearModifiedTracking()`, `modifiedRowIds()` | 1 | +90 | Partial fragment decision logic with PartialFragmentDecider |
| `PartialFragmentTest.java` (new) — 5 integration tests | 1 | ~170 | sparse update, dense update, sparse delete, round-trip, distributed sim |
| `PartialFragmentBenchmark.java` (new) — 4 benchmark tests | 1 | ~170 | 1%/60% update, 2% delete, ×5 merge rounds |
| `doc/BENCHMARK_RESULTS.md` — Partial Fragment Benchmarks section | 1 | +60 | Measured: 109ms sparse vs 4535ms dense update |
| `doc/DISTRIBUTED.md` — Partial Fragment Delta Push section | 1 | +35 | Automatic partial fragment delta, no config needed |
| `README.md` — TrackingTable feature line + test badge | 1 | +3 | 84 tests |
| `REQUIREMENTS.md` — commit 9 section + TOC + stats | 1 | +60 | |
| `CLAUDE.md` — commit/test counts | 1 | +2 | 9 commits, 84 tests |
| `costs/BUILD_COST_REPORT.md` — this section + by-commit row | 1 | +20 | |

Tests added: 9 (5 integration + 4 benchmark). Total tests: **84** (67 integration + 17 benchmark).

---

### Commit 13: NoSQL Documentation (READMEs, CLAUDE.md, REQUIREMENTS.md, NOSQL_COMPLIANCE.md, costs)

Direct orchestrator work (Claude Sonnet 4.6) — no background agents dispatched.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| `mdb-nosql-bridge/README.md` (new) — bridge design, persistence, partial fragment optimization | 1 | ~180 | Full module documentation |
| `mdb-nosql-integration/README.md` (new) — 114-test suite breakdown | 1 | ~70 | Test class descriptions |
| `README.md` — module table (nosql rows), NoSQL Support section, Gradle snippet, test badge (167→281) | 1 | +70 | |
| `CLAUDE.md` — nosql module layout, NoSQL Module Notes section, test count (167→281) | 1 | +30 | |
| `REQUIREMENTS.md` — nosql implementation commit section + TOC entry + project stats | 1 | +70 | |
| `doc/NOSQL_COMPLIANCE.md` — Grammar Files section, Change History with test counts | 1 | +25 | |
| `costs/BUILD_COST_REPORT.md` — this section + nosql implementation entry + by-commit row | 1 | +30 | |

Tests added: 0 (documentation only). Total tests: **281** (167 SQL + 114 NoSQL).

---

### Commit 14: Sub-module CODE_OVERVIEW.md reorganization (2026-06-19)

Direct implementation (Claude Sonnet 4.6) — no background agents.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| Move `CODE_OVERVIEW.md` → `doc/CODE_OVERVIEW.md` in 4 sub-modules (benchmarks, bridge, integration, server) | 4 renames | 0 | git mv, no content changes |
| Update `README.md` link in bridge, integration, server sub-modules | 3 | ~3 | `](CODE_OVERVIEW.md)` → `](doc/CODE_OVERVIEW.md)` |
| `costs/BUILD_COST_REPORT.md` — this section + by-commit row | 1 | +15 | |

Tests added: 0 (documentation reorganisation only). Total tests: **281**.

---

### Commit 12: NoSQL Bridge Implementation (mdb-nosql-bridge + mdb-nosql-integration)

Direct implementation work — worktree agent (implementation predated this session's documentation pass).

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| `mdb-nosql-bridge` module: `MdbNoSqlDatabase`, `TrackingNoSqlCollection`, `MdbCollectionSerializer`, `SimpleJson`, `NoSqlDialectFactory` | 7 | ~800 | Core bridge + pom.xml + build.gradle.kts |
| `mdb-nosql-integration` module: 114 tests across 5 test classes | 7 | ~1,800 | MongoDbIntegrationTest (26), CassandraIntegrationTest (20), NoSqlDialectComplianceTest (42), NoSqlPersistenceTest (17), NoSqlBenchmarkIntegrationTest (9) |
| `doc/NOSQL_COMPLIANCE.md` (new) | 1 | ~110 | Initial compliance document |

Tests added: 114 (all NoSQL integration). Total tests: **281** (167 SQL + 114 NoSQL).

---

### Commit 11: SQL Dialect Compliance Test Suite + doc/COMPLIANCE.md

Direct orchestrator work (Claude Sonnet 4.6) — no background agents dispatched.

| Work Item | Files | Lines | Notes |
|-----------|-------|-------|-------|
| `SqlDialectComplianceTest.java` (new) — 83 integration tests in 6 nested classes | 1 | ~500 | DdlCompliance(24), DmlCompliance(24), UpsertCompliance(5), OlapCompliance(16), ForeignKeyCompliance(8), DialectDifferences(6) |
| `doc/COMPLIANCE.md` (new) — feature support matrix, dialect differences, known limitations | 1 | ~120 | Full dialect coverage documentation |
| `README.md` — test badge (84→167), testing table updated, doc/COMPLIANCE.md in project structure | 1 | +5 | |
| `REQUIREMENTS.md` — commit 10 section + TOC entry + stats | 1 | +50 | |
| `CLAUDE.md` — total commits/tests counts | 1 | +2 | 10 commits, 167 tests |
| `costs/BUILD_COST_REPORT.md` — this section + by-commit row | 1 | +20 | |

Tests added: 83 (integration only). Total tests: **167** (150 integration + 17 benchmark).

---

## Summaries

### By Task Type

| Task Type | Agents | Total Tokens | Tool Calls | Duration |
|-----------|--------|--------------|------------|----------|
| **Code generation** (modules, server) | 1 | 95,000 | 65 | 480s |
| **Bug fixes** | 1 | 68,796 | 50 | 324s |
| **Total (agents only)** | **2** | **163,796** | **115** | **~13 min** |

### By Module

| Module | Agent Tokens | Agent Tasks | Scope |
|--------|-------------|-------------|-------|
| mdb-sql-bridge | ~120,000 | design, implementation, bug fixes | TrackingTable, Schema, factory, type conversions |
| mdb-sql-server | ~25,000 | design, implementation | PG wire v3, session, config, type mapper |
| mdb-sql-integration | ~18,000 | test writing, test fixes | 14 integration tests |

### By Commit

| Commit | Files | Lines | Agent Tokens | Agents | Scope |
|--------|-------|-------|-------------|--------|-------|
| Initial implementation | 25+ | ~3,500 | 163,796 | 2 | Full project |
| Project documentation | 8 | ~1,500 | 0 | 0 | Docs only |
| JFR benchmarks + PEX OLAP fix | 9+ | ~800 | 0 | 0 | mdb-sql-benchmarks, doc |
| Streaming cross-join + benchmark re-run | 5 | ~200 | 0 | 0 | PEX pex-sql-core, benchmarks, docs |
| lego-flow networking integration | 14 | ~1,200 | ~95,000 | 1 | mdb-sql-server, mdb-sql-integration |
| Distributed MDB backend support | 16+ | ~1,600 | 0 | 0 | mdb-sql-bridge, mdb-sql-server, mdb-sql-integration, doc |
| Temporary namespace (_temp) support | 16+ | ~1,400 | ~95,000 | 1 | pex-sql-core, pex-sql-dialects, mdb-sql-bridge, mdb-sql-server, mdb-sql-integration, mdb-sql-benchmarks |
| executeBatch, hash-index, ON CONFLICT early-out, default values | 8 | ~1,500 | 0 (orchestrator only) | 0 | mdb-sql-bridge, mdb-sql-server, mdb-sql-integration, mdb-sql-benchmarks |
| Unit tests + bug fix + CODE_OVERVIEW docs | 14 | ~1,500 | 0 (orchestrator only) | 0 | mdb-sql-bridge, mdb-sql-server, all CODE_OVERVIEW.md files |
| Partial fragment support: tracking, tests, benchmarks, docs | 9 | ~610 | 0 (orchestrator only) | 0 | mdb-sql-bridge, mdb-sql-integration, mdb-sql-benchmarks, doc |
| SQL dialect compliance test suite + doc/COMPLIANCE.md | 6 | ~700 | 0 (orchestrator only) | 0 | mdb-sql-integration, project root, docs |
| NoSQL bridge implementation (mdb-nosql-bridge + integration) | 15 | ~2,600 | 0 (direct) | 0 | mdb-nosql-bridge, mdb-nosql-integration, doc |
| NoSQL documentation (READMEs, CLAUDE.md, REQUIREMENTS.md, costs) | 7 | ~475 | 0 (orchestrator only) | 0 | all nosql modules, root |
| CLAUDE.md generic attribution + Gradle build updates | 8 | ~29 | 0 (direct) | 0 | CLAUDE.md, all build.gradle.kts |
| Sub-module CODE_OVERVIEW.md reorganisation | 8 | ~18 | 0 (direct) | 0 | mdb-sql-benchmarks, mdb-sql-bridge, mdb-sql-integration, mdb-sql-server |
| Java 24->25 upgrade + CLAUDE.md->AGENTS.md rename | 4 | ~10 | 0 (direct) | 0 | pom.xml, build.gradle.kts, AGENTS.md |
| **Total** | **164+** | **~17,632** | **353,796** | **4** | |

---

<a id="limitations"></a>
## Limitations

### What IS tracked
- **Background agent token usage**: Every agent session that performed work reports `subagent_tokens`, `tool_uses`, and `duration_ms`. These are captured above.

### What is NOT tracked
- **Orchestrator (main agent) token usage**: The coordinating agent that reads files, makes decisions, dispatches agents, fixes issues, and manages commits does NOT have access to its own token consumption. Estimated 30-50% of total tokens.
- **Input vs output token split**: The token metric is a single number — it does not distinguish prompt tokens from completion tokens.
- **Cost in dollars**: Without knowing the exact model and input/output split, dollar costs cannot be calculated.
- **Cache hit rates**: Anthropic's prompt caching can significantly reduce costs; this data is not exposed.

### Estimated Total (with orchestrator)

| Component | Estimated Tokens |
|-----------|-----------------|
| Background agents (tracked) | ~163,796 |
| Orchestrator (estimated 40%) | ~109,000 |
| **Estimated grand total** | **~273,000** |

---

## Efficiency Metrics

| Metric | Value |
|--------|-------|
| Lines of code per 1K agent tokens | ~21 lines |
| Tests per 1K agent tokens | ~0.09 tests |
| Agent tokens per module | ~55K average |
| Agent tokens per test | ~11,700 |
| Wall time (agent) | ~13 min total |
| Fix iteration rate | 1 fix session (of 2 total = 50%) |

---

## Recommendations for Future Sessions

1. **Pre-grant Bash permissions** — agents failed less when `mvn test` was pre-allowed
2. **Design plan first** — having `doc/MDB_SQL.plan` reduced ambiguity during implementation
3. **PEX API reference** — reading PEX source before writing bridge code would reduce fix iterations
