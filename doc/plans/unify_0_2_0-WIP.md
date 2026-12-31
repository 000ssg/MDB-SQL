# unify_0_2_0 — Working State

**Single source of truth** for the effort planned in [unify_0_2_0-PLAN.md](unify_0_2_0-PLAN.md).
Decisions and measurements land here first; module docs and
`doc/REQUIREMENTS.md` are updated in the same commit as each phase.

Status legend: ⬜ open · 🟦 in progress · ✅ done · ⛔ blocked

## Decisions log

| # | Date | Decision | Evidence |
|---|------|----------|----------|
| D-1 | 2026-12-30 | Execution order: MDB-SQL LAST (after PEX, MDB, RWAMP) — its interop cells run against the upgraded sibling `unify_0_2_0` artifacts (all 0.2.0-SNAPSHOT). | owner directive; pom.xml sibling pins |
| D-2 | 2026-12-30 | Interop: formalize existing `InteroperabilityTest` (PEX↔MDB↔MDB-SQL, in `mdb-sql-bridge` tests) into an opt-in `interop-tests` module + dedicated CI job (`run-interop`). No Docker — the reference implementations are the sibling projects (installed from `master` in CI). | cleanup-1 commit be4c8c4; CI sibling-install steps |
| D-3 | 2026-12-30 | Coverage: Maven-only jacoco profile (no check) + report-only CI gate → replace with Gradle `coverageFloors` + `jacocoCoverageGate` (80 % default, ratcheted baselines; benchmarks/demos/integration out of scope). | ci.yml coverage-gate; pom.xml jacoco-coverage profile |
| D-4 | 2026-12-30 | Spec pinning: sibling artifact pins (mdb/pex/lego-flow 0.2.0-SNAPSHOT) + per-dialect standard references recorded in `doc/COMPLIANCE.md` (single home). | pom.xml properties |
| D-5 | 2026-12-31 | PEX dialect topology: the upgraded PEX split the dialect layer into per-dialect modules — the shared `pex-sql-dialects` no longer registers dialects at runtime. MDB-SQL keeps the shared dep (the `DialectDatabase` API) and adds the concrete `pex-sql-dialect-{postgresql,mysql,oracle,mssql}` (all four — the bridge factory serves any dialect) + `pex-nosql-dialect-{mongodb,cassandra}` at every declaration site (both reactors). Pins unchanged (0.2.0-SNAPSHOT) — topology adaptation, not a pin change. | fresh mvn/gradle runs 2026-12-31: first run failed with "No SqlDialect registered for ORACLE/…"; green after the dep additions |
| D-6 | 2027-01-01 | CI sibling reference: ci.yml installs the sibling reference artifacts from the siblings' `master` branches — no branch references in CI (user directive 2027-01-01). Why it looked like a branch pin: the sibling unify_0_2_0 topology (D-5) was not on their `master` until merged. Avoidance: the sibling unify_0_2_0 branches are pushed and the user merges them into `master` BEFORE merging MDB-SQL — the merge-order constraint is recorded in the ci.yml header + root AGENTS.md CI Behavior, not encoded in the CI itself. | user message 2027-01-01; merge-order constraint |

## Baseline (measured)

| Metric | Value | Source |
|--------|-------|--------|
| Modules | 7 (bridge, server-impl, integration, benchmarks, nosql-bridge, nosql-integration, demos) | settings.gradle.kts, pom.xml @ 36d5ce9 |
| Version | 0.2.0-SNAPSHOT (pom + siblings same) | pom.xml |
| Sibling pins | mdb 0.2.0-SNAPSHOT, pex 0.2.0-SNAPSHOT, lego-flow 0.2.0-SNAPSHOT | pom.xml properties |
| Interop | `InteroperabilityTest` in mdb-sql-bridge (normal build) | cleanup-1 be4c8c4 |
| Coverage floors | none (report-only gate) | ci.yml, pom.xml |
| Test counts | no badge home | README.md |

## Phase checklists

### Phase 1 — Structure & docs (done 2026-12-31)
- [x] clone `doc/DOCUMENTATION_PRINCIPLES.md` (appendix instantiated for MDB-SQL)
- [x] root `REQUIREMENTS.md` → `doc/REQUIREMENTS.md` (legacy entries untouched; new entries append at the bottom)
- [x] `PROGRESS.md`
- [x] root AGENTS.md extended — full rewrite to the sibling-project guide shape (doc scoping, module structure, build consistency incl. sibling artifact pins + artifactId overrides, coverage policy, CI policy, verification checklist); cost tracking / TOC maintenance / date stamps dropped
- [x] per module (7): `AGENTS.md` + `CLAUDE.md` symlink
- [x] `doc/` for nosql-bridge, nosql-integration (ARCHITECTURE + REQUIREMENTS seeded)
- [x] CODE_OVERVIEW → ARCHITECTURE conversion (4 modules + root `doc/`; ASCII → tables/Mermaid, per-suite counts dropped)
- [x] `doc/COMPLIANCE.md`: sibling-pin + dialect-standard spec section (D-4); run-narrative sections removed
- [x] READMEs: benchmarks, demos; badge block in all 7 (count values provisional — fixed in Phase 4)
- [x] commit + REQUIREMENTS entry

### Phase 2 — Build & deps (done 2026-12-31)
- [x] `mdbSqlVersion=0.2.0-SNAPSHOT` in gradle.properties; root build uses it (`version = property("mdbSqlVersion")`; publish exclusion renamed `nonPublishedProjects` to match the siblings, gains `mdb-sql-demos`)
- [x] reactor consistency (7 modules, both reactors) — `mdb-sql-demos` gained a `pom.xml` (deps mirrored from its Gradle build; `pex-base` + `slf4j-simple` dependencyManagement entries added)
- [x] sibling resolution verified against upgraded PEX/MDB local publishes — PEX/MDB (unify_0_2_0) + lego-flow (master) re-published to mavenLocal; the upgraded PEX dialect split required the per-dialect dep additions (D-5)
- [x] commit + REQUIREMENTS entry

### Phase 3 — Coverage policy (done 2026-12-31)
- [x] `coverageFloors` + `jacocoCoverageGate` (80 % default, ratcheted baselines; benchmarks/demos out of scope)
- [x] baseline measured (fresh run) → table below
- [x] pin tests for timing-flipping branches — AUDIT: N/A (no timing branches in bridge/server-impl main code; recorded in the ledger)
- [x] commit + REQUIREMENTS entry

Baseline table (measured 2026-12-31):

| module | line % | floor |
|--------|--------|-------|
| mdb-sql-bridge | 45.11 | 45 |
| mdb-sql-server-impl | 6.27 | 5 |
| mdb-sql-integration | — (test-only) | — |
| mdb-nosql-integration | — (test-only) | — |
| mdb-nosql-bridge | — (no in-module tests) | — |
| mdb-sql-benchmarks / mdb-sql-demos | — (out of scope) | — |
| **aggregate (2 in-scope)** | **30.2** | **30** |

### Phase 4 — Testing (done 2026-12-31)
- [x] fresh full suite: Maven + Gradle (siblings from local Maven) — 425/0/0 both reactors
- [x] latch-based audit — 1 fix (DistributedSqlTest readiness sleep removed; port bound synchronously in start()); remaining 4 sites compliant (2 poll intervals w/ deadline, 2 benchmark heap-sampling pauses)
- [x] badges = fresh counts — root 281→425; bridge 92→107; integration 153→150; benchmarks 13→17; nosql-integration 114→118 (server-impl/nosql-bridge/demos unchanged); root Testing table rebuilt with per-suite numbers
- [x] per-module test-coverage policy in doc/REQUIREMENTS.md — 5 module files created (bridge/server-impl/integration/benchmarks/demos, Phase 1+2+4 entries), 2 nosql files appended; demos doc/ tier completed (NEW doc/ARCHITECTURE.md)
- [x] commit + REQUIREMENTS entry

### Phase 5 — Interop (done 2026-12-31)
- [x] `mdb-sql-interop-tests` module (opt-in, not in normal build; pom + Gradle mirror — named per the repo's module-prefix convention; the WIP shorthand was `interop-tests`)
- [x] moved the 8 InteroperabilityTest methods (14 execs) into cells: `BridgeRoundTripInteropTest` (3), `MultiDialectInteropTest` (12 = 3×4 dialects), `OlapInteropTest` (3). Smoke-cell decision: `fullPipeline_createTableInsertSelect` stays in `mdb-sql-bridge` as the one in-build smoke test (normal build always checks the contract). Wire cell: NOT added — wire coverage lives in-build in `mdb-sql-integration` (PgWireProtocolTest/NetworkTransportTest); duplicating it in the interop module adds nothing. Recorded in the module doc/REQUIREMENTS.md + root entry.
- [x] cell expansion: `multiDialect_joinRoundTrip` (JOIN × 4 dialects — joins were previously exercised only on POSTGRESQL)
- [x] `doc/ci-groups.md` + `doc/COMPATIBILITY.md` (matrix + doc sync rule)
- [x] local run against upgraded PEX/MDB (mavenLocal): Gradle 18/18 + Maven 18/18 green (all four dialects, incl. the new JOIN cell); normal builds unaffected (411/0/0 both reactors; plain build skips the module — verified SKIPPED); coverage floors re-ratcheted for the shrunken bridge scope (bridge 45→40, aggregate 30→25; ledger floor history)
- [x] commit + REQUIREMENTS entry

### Phase 6 — CI (done 2027-01-01)
- [x] ci.yml re-shape (build-once: build / test / test-macos / test-windows / coverage-gate / interoperability-tests; label policy run-coverage + run-macos + run-windows + run-interop; ubuntu always-on — macOS/Windows on-demand; sibling install from master + m2-ssg cache in every job; 429 retry wrapper; warm cache + .gitattributes LF pin; interop job = run + empty-result-set guard, no Docker — the interop-sql group is in-process)
- [x] build-once build-file wiring: `outputs.cacheIf { false }` on all Test tasks; `primeJacocoAgent` (registered in the enableCoverage block, build job runs with `-PenableCoverage=true`) + `resolveTestRuntime` priming tasks in root `build.gradle.kts`; NEW `.gitattributes`
- [x] release.yml / publish-hotfix.yml verified current: coordinated-release-tag comment fixed in release.yml (the command already cloned the matching sibling tag); full-suite runs (the `-x :mdb-sql-benchmarks:test` exclusions removed — benchmarks are JFR tests in the verified run set, and publishing already skips non-published modules); GITHUB_TOKEN env on the hotfix test step
- [x] local verification: build-job invocations (`classes testClasses primeJacocoAgent -PenableCoverage=true` → 8/8 modules primed; `resolveTestRuntime` → 8/8) + warm `clean test` run (compiles FROM-CACHE, test tasks executed live, 0 `:test FROM-CACHE`, interop SKIPPED)
- [x] commit + REQUIREMENTS entry

### Phase 7 — Final verification (done 2027-01-01)
- [x] both builds green — `mvn clean test` 411/0/0; `./gradlew clean test` 411/0/0
- [x] gate passes — `./gradlew test -PenableCoverage=true jacocoTestReport jacocoCoverageGate`: bridge 44.3 % ≥ 40, server-impl 6.3 % ≥ 5, aggregate 29.7 % ≥ 25 → `coverage-gate: PASS`
- [x] interop green — `:mdb-sql-interop-tests:test -PskipInteropTests=false` 18/18
- [x] docs verified per DOCUMENTATION_PRINCIPLES §6 — structural pass (backticked identifiers + code samples vs source) found ONE stale pre-rewrite identifier `InMemoryMdbNamespace` (no such class) plus the pre-rewrite `factory.create*Engine()` builder-API samples and the stale `MdbSqlServerConfig` field table (old `namespace`/`engineType`/`maxConnections`/`queryTimeoutMs`) + `JDK 24` (toolchain is 25). Fixed AND recorded in the module REQUIREMENTS docs (a doc fix is a change like any other):
  - root `README.md` — Usage samples (OLTP/OLAP/multi-dialect/mixed) → static `DialectEngineFactory.oltp/olap/streaming/mixed`; Configuration Reference table + builder sample → the real `MdbSqlServerConfig` fields; `JDK 24` → `JDK 25`
  - `mdb-sql-integration/README.md` — `IntegrationTestBase` prose + samples → per-test `dialectDb`/`execute`/`executeUpdate`/`dialectFor`; Test Infrastructure `InMemoryMdbNamespace` → `FileTableDescriptorStore`; "Adding New Tests" sample
  - `mdb-sql-bridge/README.md` — `DialectEngineFactory` sample → static factory over storage primitives
  - numerical pass (badges = fresh run) + semantic pass (conventions vs code) re-confirmed clean post-fix
- [x] PROGRESS.md closed-out summary
- [x] WIP.md frozen (this ledger)

### FROZEN (2027-01-01)

All seven phases complete and verified. This WIP ledger is frozen: further
unify_0_2_0 work (e.g. the coverage climb targets) belongs to the coverage
ledger [coverage/WIP_COVERAGE.md](coverage/WIP_COVERAGE.md), not here. The
commit-based history lives in `doc/REQUIREMENTS.md`.
