# MDB-SQL — Development Guide

## Project Purpose

SQL/NoSQL bridge over MDB columnar storage: wires **PEX-SQL** (in-memory SQL
engine with dialects, OLAP, streaming) and **pex-nosql** (document store with
MongoDB/Cassandra dialects) to **MDB** (columnar Java/C++ engine), and exposes
the result over the PostgreSQL wire protocol v3. Clients use any
PostgreSQL-compatible tool — `psql`, JDBC, DBeaver — against columnar MDB data.

## Module Overview

| Module | Role |
|--------|------|
| `mdb-sql-bridge` | Core bridge: `TrackingTable`, `MdbBackedSchema`, engine factory. No networking code |
| `mdb-sql-server-impl` | PG wire v3 TCP server + `NetworkTransport` abstraction. No SQL logic |
| `mdb-sql-integration` | End-to-end SQL integration tests (no production code) |
| `mdb-sql-benchmarks` | JFR-based performance benchmarks (surefire `*Benchmark` tests) |
| `mdb-nosql-bridge` | MDB-backed NoSQL engine — mirrors pex-nosql onto MDB storage |
| `mdb-nosql-integration` | NoSQL integration tests (no production code) |
| `mdb-sql-demos` | Usage examples / `DemoRunner` scenarios (both reactors; not published) |
| `mdb-sql-interop-tests` | Opt-in interop cells: PEX ↔ MDB ↔ MDB-SQL pipeline, per-dialect SQL, OLAP/mixed (`run-interop` CI job; never in the normal build) |

Project architecture (module split, design decisions, known limitations):
[doc/ARCHITECTURE.md](doc/ARCHITECTURE.md).

## Key Interfaces

| Interface / Class | Module | Role |
|-------------------|--------|------|
| `DialectEngineFactory` | mdb-sql-bridge | Single creation entry point for all SQL engine variants (core/oltp/olap/streaming/mixed) |
| `TrackingTable` | mdb-sql-bridge | PEX `Table` dual-writing to MDB `RowStore` + lazy hash index |
| `MdbBackedSchema` | mdb-sql-bridge | PEX `Schema` with lazy MDB descriptor loading |
| `MdbSqlDatabase` | mdb-sql-bridge | PEX `InMemoryDatabase` + batch exec + temp tables + ON CONFLICT early-out |
| `SqlTypeConversions` | mdb-sql-bridge | Single source of truth for SQL↔MDB value translation |
| `MdbDdlBridge` | mdb-sql-bridge | PEX DDL ↔ MDB `SchemaEditor` relay |
| `DistributedSqlNode` | mdb-sql-bridge | Cluster coordination (MASTER starts acceptor, REMOTE connects channel) |
| `NoSqlDialectFactory` | mdb-nosql-bridge | Public API for MDB-backed MongoDB/Cassandra NoSQL databases |
| `MdbNoSqlDatabase` | mdb-nosql-bridge | In-memory NoSQL engine + MDB fragment persistence |
| `MdbSqlServer` | mdb-sql-server-impl | Lifecycle manager: wires `NetworkTransport` + `PgWireSession` |
| `PgWireSession` | mdb-sql-server-impl | Per-connection PG wire v3 state machine |
| `NetworkTransport` | mdb-sql-server-impl | Pluggable accept loop (default `BlockingTransport`, `LegoFlowTransport` alternative) |

## Code Organization

- **No direct MDB writes outside `RowStore`** — all SQL mutations go through
  `TrackingTable` → `RowStore` (addRow/removeRow/updateRow). Never use internal
  MDB APIs directly; never skip the mirror.
- **Result\<T\> monad** — use PEX's `Result<T>` for error handling throughout;
  prefer it over exceptions.
- **Row ID contract** — SQL uses a single `long rowId`; MDB decomposes
  internally into (fragmentId, rowIndex). The bridge layer owns that
  decomposition.
- **Type mappings** — DATE → LONG (epoch days), TIMESTAMP → LONG (epoch ms),
  TIME → LONG (ms since midnight), DECIMAL/BLOB → BYTE_ARRAY. Do not add new
  type mappings without updating `SqlTypeConversions`.
- **Schema persistence** — MDB's JSON-backed `TableDescriptor`;
  `MdbBackedSchema` lazy-loads tables on first access.
- **SLF4J logging** — `LoggerFactory.getLogger(ClassName.class)` throughout.
- **Builder pattern** — complex configuration objects (e.g.
  `MdbSqlServerConfig`) use builders.

## NoSQL Module Notes

`mdb-nosql-bridge` / `mdb-nosql-integration` mirror the SQL bridge patterns:
`NoSqlDialectFactory` is the public API (do not instantiate
`MdbNoSqlDatabase` directly); `TrackingNoSqlCollection` tracks modified
`_id`s for partial-fragment analysis (mirrors `TrackingTable`); `SimpleJson`
is the single JSON serializer (no external JSON libraries); all tests use
`InMemoryFragmentStore`.

## Testing

Integration tests live in `mdb-sql-integration` (SQL) and
`mdb-nosql-integration` (NoSQL). All tests use `InMemoryFragmentStore` —
volatile MDB storage, no disk I/O.

### Test Categories (SQL)

1. **DDL/DML** — CREATE TABLE, INSERT, UPDATE, DELETE (`DdlDmlBasicTest`)
2. **SELECT** — filters, joins, ORDER BY, LIMIT, aggregation (`SelectQueryTest`)
3. **OLAP** — CTEs, window functions, ROLLUP/CUBE (`OlapTest`)
4. **Multi-dialect** — Oracle, MySQL, PostgreSQL, MSSQL features (`DialectTest`,
   `SqlDialectComplianceTest`)

Extend `IntegrationTestBase` (per-test `MdbDialectDatabase`, POSTGRESQL); use
`MinimalPgClient` for wire-protocol-level assertions.

### Test Naming

- `test<Operation><Condition>` — e.g. `testCreateTableAndInsertRow`
- `test<Feature>With<Variant>` — e.g. `testSelectWithGroupBy`
- Given/When/Then structure within test methods; AssertJ for assertions

### Build and Test Commands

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

## Requirements Documentation

All requirements, design decisions, and their evolution MUST be tracked in the
requirements documents (append-only, commit-based).

**Ownership rule**:
- A change to a submodule MUST update THAT submodule's `doc/REQUIREMENTS.md`. A commit touching several submodules adds an entry to EACH affected submodule's `doc/REQUIREMENTS.md`, scoped to that module's own changes.
- The top `doc/REQUIREMENTS.md` entry for a commit keeps only the summary plus REFERENCES to the submodule entries (module path + one line each) — and carries detailed information only when the change is GLOBAL (build system, CI pipeline, cross-module behavior, new modules).
- Current-state docs (README / ARCHITECTURE / COMPLIANCE) describe the CURRENT state only — no dates, no "as of", no branch references, no "moved from X", no run-by-run narrative. History lives in git history and in the REQUIREMENTS.md documents.

## Standard Module Structure

```
module/
  README.md                 — Overview, features, quick-start, dependency badges (Tests shield = home of the test count)
  AGENTS.md                 — Module-specific conventions (references root AGENTS.md)
  CLAUDE.md                 — Symlink: CLAUDE.md -> AGENTS.md
  pom.xml                   — Maven POM
  build.gradle.kts          — Gradle build
  doc/
    ARCHITECTURE.md         — Module purpose, Mermaid diagrams, design decisions
    COMPLIANCE.md           — Spec compliance matrix (where the module implements a spec)
    REQUIREMENTS.md         — Historical requirements tracking (append-only)
  src/main/java/
  src/test/java/
```

Every leaf module MUST have all files (demos: no doc/COMPLIANCE; no tests).
New modules without these are **non-compliant** — the complete rule set (tiers,
ownership, formatting, new-module checklist, verification discipline) is
[doc/DOCUMENTATION_PRINCIPLES.md](doc/DOCUMENTATION_PRINCIPLES.md).

### Documentation Scoping (what each doc may hold)

- **AGENTS.md / CLAUDE.md** — strategic + important tactical only: module purpose, key interfaces, package breakdown, module-specific conventions/invariants, test *patterns*, 1–2 line tactical implications of recent fixes (with a pointer to ARCHITECTURE.md). **Never**: test counts (total or per-suite), CI run IDs / per-run narratives, dates, "as of", branch references, iteration stories.
- **README.md** — current overall info that MAY depend on commit: overview, features, quick-start, badges. The `Tests` shield is the home of the test count — update it when the count changes.
- **doc/ARCHITECTURE.md** — design decisions + distilled rationale (mechanism + invariant). No run-by-run narrative, no dates.
- **doc/REQUIREMENTS.md** — append-only history: per-commit entries, CI run numbers, iteration sequences, the "why it took N iterations" record.

### Documentation Format Rules
- **README.md**: Must include shields (Java, Version, Tests, License). Mermaid or text diagrams only — no ASCII art.
- **doc/ARCHITECTURE.md**: Mermaid diagrams (graph TD, LR, sequenceDiagram) — no ASCII art
- **doc/COMPLIANCE.md**: spec sections → status → test ref
- **doc/REQUIREMENTS.md**: Commit-based entries (append-only, historical)
- **AGENTS.md**: References root AGENTS.md with a relative link; carries no volatile per-commit info (see Documentation Scoping)

## Build System Consistency

**CRITICAL**: Two independent build systems (Maven and Gradle) with different
module resolution strategies.

### Key Differences
1. **Maven root POM declares all top-level modules** and centralizes every inter-module and sibling dep's version in one `dependencyManagement` block (child POMs declare `ssg` deps version-less). Adding a new inter-module dependency requires a matching `dependencyManagement` entry — a version-less dep with no entry makes the entire reactor fail to load.
2. **Gradle uses settings.gradle.kts** — declares all modules; inter-module deps are `project(...)` references.
3. **Dependency groupId is `ssg`** — never `ssg.mdb` / `ssg.pex`.
4. **Sibling artifact pins** — `ssg:mdb`, `ssg:pex`, `ssg:lego-flow-wamp` are
   pinned at `0.2.0-SNAPSHOT` (`gradle.properties` `mdbVersion`/`pexVersion`/
   `legoFlowVersion`; root POM `<properties>`; own version from
   `mdbSqlVersion`). Resolution order: local Maven repository first, GitHub
   Packages fallback. A pin change is a decision logged in the WIP ledger —
   never a silent bump. PEX's dialect layer is split into per-dialect
   modules: declare the shared `pex-sql-dialects` (the `DialectDatabase`
   API) plus the concrete `pex-sql-dialect-{postgresql,mysql,oracle,mssql}`
   / `pex-nosql-dialect-{mongodb,cassandra}` — the shared artifact alone no
   longer registers dialects at runtime.
5. **Published artifact names differ from project names** — GitHub Packages
   artifactIds carry a project prefix (`mdb-sql-project-bridge`,
   `mdb-nosql-project-bridge`, …) to avoid collisions with the sibling
   projects (all share groupId `ssg`); the overrides live in root
   `build.gradle.kts` `artifactIdOverrides` (Gradle) and each module's
   POM (Maven).
6. `mdb-sql-demos` is in both reactors but excluded from publishing
   (root `build.gradle.kts` `nonPublishedProjects`; the module pom has no
   distribution configuration); `mdb-sql-benchmarks` is likewise in both
   reactors but not published.

### Pre-Approved Build Commands
```bash
mvn install -DskipTests
./gradlew test
```

### Verification Checklist
- [ ] `mvn compile -DskipTests` succeeds
- [ ] `./gradlew test` succeeds
- [ ] No module references a non-`ssg` groupId for inter-module deps
- [ ] All modules with tests declare JUnit + AssertJ test dependencies
- [ ] Both reactors list the same module set (8 modules; benchmarks + demos + interop-tests not published)

## Coverage Policy

- JaCoCo attaches ONLY with `-PenableCoverage=true` (Gradle) — normal builds
  pay zero instrumentation cost. The Maven `-Pjacoco-coverage` profile is a
  local aggregate-report convenience (no check); the CI gate is the
  `coverage-gate` job running the Gradle `jacocoCoverageGate`.
- The Coverage Gate is a REAL gate: per-module LINE floor (80 % default,
  ratcheted baseline floors in root `build.gradle.kts` `coverageFloors`),
  aggregate floor in the same file; missing exec data hard-fails.
  `mdb-sql-benchmarks` / `mdb-sql-demos` are OUT of the floor; test-only
  modules (`*-integration`, `mdb-sql-interop-tests`) and `mdb-nosql-bridge`
  (suite lives in mdb-nosql-integration) are skipped with a log line.
- Floors are ratchets calibrated to the measurement with a variance margin.
  Raise a module's floor in `build.gradle.kts` `coverageFloors` once its
  coverage climbs. A zero-headroom floor plus CI timing variance flips the
  gate — the fix is pin tests (see Testing), never lowering the floor.
- The ledger lives in `doc/plans/coverage/WIP_COVERAGE.md` (baseline, skip
  policy, climb targets); per-module coverage policy entries go to each
  module's `doc/REQUIREMENTS.md`.

## Testing Guidelines for CI Reliability

### Anti-Patterns to Avoid

1. **Fixed Thread.sleep() Without Latch Verification** ❌ — never use
   `Thread.sleep(N)` as the primary mechanism to wait for async operations on
   CI runners. Use `CountDownLatch` with generous timeouts + latch verification
   AFTER the operation.
2. **Insufficient Polling Timeouts** ❌ — never use fixed timeouts < 5 seconds
   for operations involving network I/O or executor scheduling on CI runners.
   Minimum 5 seconds for simple operations, 10 seconds for server-side
   processing. Poll every 50 ms.
3. **Warmup Requests for Readiness** ❌ — never rely on extra "warmup"
   requests before real operations. Use a dedicated readiness signal
   (callback/health check).

### Pre-Approved Build Commands

**Maven:** `mvn clean install`

**Gradle (full test suite):** `./gradlew test`

### Structural Rules

1. **Never write directly to MDB** — all mutations go through `TrackingTable`
   and `RowStore`.
2. **Type mapping is centralized** — `SqlTypeConversions` is the single source
   of truth for SQL↔MDB type translation.
3. **Root POM groupId is ssg** — all child module dependency declarations must
   use this groupId.
4. **Sibling pins** — lego-flow / MDB / PEX at `0.2.0-SNAPSHOT`; see Build
   System Consistency.

### Final Verification Protocol (MUST run before reporting "verified")

**Before any PR, run BOTH build systems:**

1. **Maven:** `mvn clean test`
2. **Gradle:** `./gradlew clean test`

(`clean` gives the fresh state; Test tasks never restore from the build
cache — `outputs.cacheIf { false }` in `build.gradle.kts` — so the suite
runs live without `--rerun-tasks`.)

**NEVER report "verified" without explicitly running BOTH Maven and Gradle clean test commands.**

### CI Behavior

- **Build once, test per platform**: the `build` job (ubuntu) is the ONLY
  Maven Central client for the run — ONE dependency download + ONE full
  compile per pipeline run, priming the shared OS-agnostic warm cache
  (`modules-2`, `build-cache-1`, wrapper), the JaCoCo agent jar
  (`primeJacocoAgent` — registered only with `-PenableCoverage=true`), and
  every module's test runtime classpath (`resolveTestRuntime`). The
  per-platform test jobs are TEST ONLY — compile outputs restore
  FROM-CACHE from the build job, and Test tasks never enter the build
  cache (`outputs.cacheIf { false }` in `build.gradle.kts`), so every job
  runs the suite live (no `clean`/`--rerun-tasks`)
- **ubuntu is the always-on platform**; `run-macos` and `run-windows`
  labels on a PR enable the optional platform runs (disabled by default)
- The coverage gate is a REAL gate (the `coverage-gate` job: per-module
  LINE floors + aggregate floor, root `build.gradle.kts`
  `jacocoCoverageGate`), **disabled by default on PRs** — it runs
  automatically on push to `master`/`productize`, or on a PR with the
  `run-coverage` label
- Interop runs ONLY in the `interoperability-tests` job (opt-in,
  `run-interop` label); `mdb-sql-interop-tests` is never in the normal
  build (doc/ci-groups.md, doc/COMPATIBILITY.md)
- Sibling reference artifacts (ssg:mdb, ssg:pex, ssg:lego-flow-wamp at
  0.2.0-SNAPSHOT) are installed to the local Maven repository from the
  siblings' `master` branches before every job (mavenLocal is first in
  the resolution order). **Merge-order dependency**: the 0.2.0 build
  requires the siblings' unify_0_2_0 topology (PEX per-dialect modules,
  D-5) on their `master` — merge the sibling branches before MDB-SQL
  (ci.yml header)
- Checkout line endings are pinned LF by `.gitattributes` — a CRLF checkout
  changes the warm-cache key (hashFiles) AND every build-cache input hash,
  defeating the whole warm cache on Windows
- Node.js 24 forced via `FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: true`

## Documentation & Graphics Guidelines

### Mermaid Graphics (REQUIRED)
Always use Mermaid diagrams instead of ASCII graphics. Use Mermaid `graph TD` or `graph LR` for architecture diagrams. Use Mermaid sequence diagrams for protocol flows.

### Documentation Update Checklist
Before committing changes that affect code structure:
1. Update README.md: module descriptions, build instructions
2. Update module docs — if the module's public API changed
3. Update AGENTS.md: add any new structural rules or build system changes
