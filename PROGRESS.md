# PROGRESS — unify_0_2_0

Live status of the unify_0_2_0 effort. FROZEN after Phase 7; history lives
in `doc/REQUIREMENTS.md`.

## Phase status

- [x] Phase 0: branch `unify_0_2_0` + plan + WIP
- [x] Phase 1: structure & docs
- [x] Phase 2: build & deps (siblings from the upgraded PEX/MDB unify branches)
- [x] Phase 3: coverage policy (Gradle real gate, 80 % floors)
- [x] Phase 4: testing (fresh 425/0/0 both reactors; latch audit 1 fix; badges refreshed; per-module coverage policy entries)
- [x] Phase 5: interop (opt-in mdb-sql-interop-tests module, 18/18 local green, doc/ci-groups.md + doc/COMPATIBILITY.md)
- [x] Phase 6: CI (build-once ci.yml re-shape, priming tasks, cacheIf{false}, .gitattributes, release/hotfix verified)
- [x] Phase 7: final verification + docs sync (both builds green, gate PASS, interop 18/18; §6 doc pass fixed pre-rewrite API in three READMEs)

## Key facts (verified)

- 7 flat modules (no aggregators); groupId `ssg`; packages under `ssg.mdb.sql`
  / `ssg.mdb.nosql`. `mdb-sql-demos` is Gradle-only today (no pom.xml) —
  Phase 2 makes the module set identical in both reactors.
- Sibling pins: `ssg:mdb`, `ssg:pex`, `ssg:lego-flow-wamp` all
  `0.2.0-SNAPSHOT` — resolved from local Maven (CI installs the siblings
  from their repositories first).
- Dual build: Maven + Gradle (Kotlin DSL); `junitPlatformVersion = "1.11.4"`.
- Existing pre-unify assets kept and formalized: `InteroperabilityTest`
  (PEX↔MDB↔MDB-SQL) in `mdb-sql-bridge` tests, `release.yml` +
  `publish-hotfix.yml` workflows.

## Closed out (2027-01-01)

All seven phases complete. Final state:

- **Build** — 8-module set identical in Maven + Gradle; sibling pins
  `0.2.0-SNAPSHOT` adapted to the PEX per-dialect topology (D-5); full suite
  411 / 0 / 0 in both reactors.
- **Coverage** — real Gradle gate (`jacocoCoverageGate`, `-PenableCoverage=true`
  only): LINE floors bridge 40 / server-impl 5, aggregate 25 (ratcheted
  baselines); PASS at 44.3 % / 6.3 % / 29.7 %. Climb targets:
  `doc/plans/coverage/WIP_COVERAGE.md`.
- **Interop** — opt-in `mdb-sql-interop-tests` (18 cells, green), one in-build
  smoke cell in `mdb-sql-bridge`; `run-interop` CI job.
- **CI** — build-once / test-per-platform: `build` (the only Maven Central
  client — warm cache + `primeJacocoAgent` + `resolveTestRuntime`), `test`
  (ubuntu always-on) + `test-macos` / `test-windows` (labels), `coverage-gate`
  (push or `run-coverage`), `interoperability-tests` (PR + `run-interop`).
  Siblings installed from their `master` branches only (D-6) — **merge-order
  constraint: the sibling unify_0_2_0 branches land on `master` BEFORE MDB-SQL
  merges** (ci.yml header + AGENTS.md).
- **Docs** — full doc tier in all 8 modules; §6 verification passes done; the
  stale pre-rewrite API in three READMEs (root, mdb-sql-integration,
  mdb-sql-bridge) fixed and recorded in the module REQUIREMENTS docs.

This file is frozen with the ledger; commit-based history lives in
`doc/REQUIREMENTS.md`.
