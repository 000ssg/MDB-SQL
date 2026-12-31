# MDB-SQL — unify_0_2_0: Clone lego-flow master Discipline

**Status**: active — execution tracked in [WIP.md](unify_0_2_0-WIP.md)
**Start**: 2026-12-30 · **Branch**: `unify_0_2_0` (cut from `master` incl. `cleanup-1`)
**Reference**: lego-flow `master` — structure and policy only. MDB-SQL keeps its
own domain (SQL/NoSQL bridge over MDB storage, server implementations).

**Execution order**: MDB-SQL is modified **LAST** — it depends on PEX and MDB
(sibling artifacts `0.2.0-SNAPSHOT` from their `unify_0_2_0` work) and on
lego-flow. PEX → MDB → RWAMP first; MDB-SQL after, so the interop cells run
against the upgraded siblings.

## 1. Intent

1. **Structure & docs** — per-module `AGENTS.md` + symlinked `CLAUDE.md`
   (root pair exists; **no module has the pair**), `doc/{ARCHITECTURE,
   REQUIREMENTS,COMPLIANCE}.md` (CODE_OVERVIEW → ARCHITECTURE conversion;
   `mdb-nosql-bridge`/`mdb-nosql-integration` have **no doc/ at all**),
   `doc/DOCUMENTATION_PRINCIPLES.md`, `PROGRESS.md`, badge READMEs
   (`mdb-sql-benchmarks`, `mdb-sql-demos` lack READMEs), `doc/plans/` + WIP.
   Root `REQUIREMENTS.md` → `doc/REQUIREMENTS.md`.
2. **Build & deps** — version already 0.2.0-SNAPSHOT; siblings pinned
   (`mdb.version`/`pex.version`/`lego-flow.version` = 0.2.0-SNAPSHOT) — keep,
   document the pinning in `doc/COMPLIANCE.md` (spec pinning: SQL dialect
   standards per dialect + WAMP-free — this is the SQL/NoSQL bridge: pin the
   dialect standard versions the compliance matrix references).
3. **Coverage policy** — real per-module line floors + aggregate floor with
   `jacocoCoverageGate` (lego-flow pattern; Maven-only jacoco today, no check;
   CI coverage-gate is report-only). `benchmarks`/`demos`/integration-tagged
   tests out of scope.
4. **Testing** — fresh verification (needs sibling artifacts in local Maven);
   latch-based audit; badge counts.
5. **Interop** — **formalize the existing `InteroperabilityTest`
   (PEX↔MDB↔MDB-SQL)**: move/expand into an opt-in `interop-tests` module
   (not in the normal build; `run-interop` label on CI; CI installs sibling
   artifacts from `master` first — no Docker needed, the reference
   implementations are the sibling projects themselves). Dependency mirror
   rule (Gradle ↔ `interop-tests/pom.xml`) + doc sync rule (`doc/ci-groups.md`
   + `doc/COMPATIBILITY.md`).
6. **CI pipeline** — lego-flow-shaped label/tag-controlled tasks: ubuntu
   always-on, `run-macos`/`run-windows`/`run-coverage` labels, coverage gate on
   push or label, interop job on `run-interop`, release `v*` + hotfix dispatch
   (both present — verify current).

## 2. Gap matrix (measured 2026-12-30, `unify_0_2_0` @ 36d5ce9)

| Area | lego-flow master | MDB-SQL today | Gap |
|------|------------------|---------------|-----|
| Root docs | principles, PROGRESS, REQUIREMENTS in `doc/` | `doc/` = {BENCHMARK_RESULTS, CODE_OVERVIEW, COMPLIANCE, DISTRIBUTED, MDB_SQL.plan, NOSQL_COMPLIANCE, RELEASE_PROCEDURE}; `REQUIREMENTS.md` at ROOT; no principles, no PROGRESS, no plans | principles/progress/plans missing; REQUIREMENTS placement |
| Module docs | per module: README + AGENTS + CLAUDE + doc/{ARCHITECTURE,COMPLIANCE,REQUIREMENTS} | READMEs 5/7 (missing: benchmarks, demos); `doc/CODE_OVERVIEW.md` in 4 modules; **nosql-bridge/integration: no doc/**; **no AGENTS/CLAUDE in any module** | module tier missing |
| Root AGENTS.md | full guide | 390-line dev guide with good "Development Practices" (requirements format, commit practices) | extend to full guide (scoping, structure, build, CI, checklist) |
| Build | all modules in both reactors; version property | dual build; sibling dep resolution via local Maven install in CI | verify reactor consistency; `mdbSqlVersion` property |
| Deps | pinned | `mdb`/`pex`/`lego-flow` all 0.2.0-SNAPSHOT ✓ | document pinning (spec section) |
| Coverage | `coverageFloors` + gate | Maven-only jacoco profile, no check; CI coverage-gate = report-only (GitHub Packages auth for siblings) | no enforcement |
| Interop | opt-in module + CI job + doc sync | `InteroperabilityTest` (PEX↔MDB↔MDB-SQL) INSIDE `mdb-sql-bridge` tests (runs in normal build once siblings installed) | formalize as opt-in module + dedicated CI job |
| CI | label policy; coverage push-or-label; release v*; hotfix dispatch | build matrix + `run-windows` label + coverage-gate always-on (inverted `skip-coverage`); release + hotfix present | re-shape; interop job |

## 3. Phase plan

Every phase ends with: a commit, a WIP.md entry, a `doc/REQUIREMENTS.md`
entry (append-only), and module doc updates where applicable.

| Phase | Scope | Why this order |
|-------|-------|----------------|
| 0 | branch + this plan + WIP (done 2026-12-30) | planning before work |
| 1 | **Structure & docs** — clone `doc/DOCUMENTATION_PRINCIPLES.md`; root `doc/REQUIREMENTS.md` (move); `PROGRESS.md`; per-module `AGENTS.md` + `CLAUDE.md` symlink (7); `doc/` for nosql-bridge/integration (ARCHITECTURE + REQUIREMENTS seeded); CODE_OVERVIEW → ARCHITECTURE conversion; `doc/COMPLIANCE.md` gets the sibling-pin + dialect-standard spec section; READMEs for benchmarks/demos; badge block in all | structural first (owner directive) |
| 2 | **Build & deps** — `mdbSqlVersion=0.2.0-SNAPSHOT` in gradle.properties; reactor consistency (7 modules both reactors); sibling resolution verified against the UPGRADED PEX/MDB `unify_0_2_0` local publishes | depends on PEX/MDB branches being done (execution order) |
| 3 | **Coverage policy** — `coverageFloors` + `jacocoCoverageGate` (80 % default, ratcheted baselines; benchmarks/demos/integration out of scope); measure baseline; pin tests where timing flips | needs Phases 1-2 |
| 4 | **Testing** — fresh full-suite verification (Maven + Gradle, siblings from local Maven); latch-based audit; badge counts; per-module test-coverage policy | same fresh run feeds the baseline |
| 5 | **Interop** — extract `InteroperabilityTest` into `interop-tests/` module (opt-in `-PskipInteropTests=false`; PEX↔MDB↔MDB-SQL cells: SQL bridge round-trips, NoSQL bridge, server-impl wire); expand per reasonable cell (dialect coverage across PEX dialects via the bridge); `doc/ci-groups.md` + `doc/COMPATIBILITY.md`; run locally, record in WIP.md | after tests green; needs upgraded siblings (Phase 2) |
| 6 | **CI** — re-shape `ci.yml` (label policy; real coverage-gate job; interop job on `run-interop` with sibling install steps); release/hotfix verified | CI encodes final behavior |
| 7 | **Final verification + docs sync** — checklist per DOCUMENTATION_PRINCIPLES §6; PROGRESS.md summary; WIP frozen | evidence before closing |

### Phase 3 sub-steps (coverage)

1. measure: `./gradlew test -PenableCoverage=true jacocoTestReport` (fresh;
   integration tag excluded);
2. per-module line % → WIP.md baseline table;
3. floors: 80 % default; below-80 % modules floored at next lower 5 % step;
4. pin tests for timing-flipping branches (server-impl session/wire paths are candidates);
5. ledger: `doc/plans/coverage/WIP_COVERAGE.md`.

### Phase 5 sub-steps (interop)

1. `interop-tests/` skeleton: `AGENTS.md` + `CLAUDE.md` symlink, `pom.xml`,
   root `build.gradle.kts` `setupInteropTestsModule` (opt-in), settings include;
2. move `InteroperabilityTest` cells here (bridge round-trips, dialect
   coverage, server-impl wire tests) — remove from `mdb-sql-bridge` normal
   build (or keep a thin in-build smoke cell and put the full matrix in the
   module — decision recorded in WIP.md);
3. expand cells where reasonable (per-dialect SQL features through the bridge);
4. doc sync: `doc/ci-groups.md` + `doc/COMPATIBILITY.md`;
5. run locally against upgraded PEX/MDB artifacts, record results in WIP.md.

## 4. Documentation deliverables

| Artifact | Location |
|----------|----------|
| Doc policy (cloned) | `doc/DOCUMENTATION_PRINCIPLES.md` |
| Per module | `<module>/AGENTS.md`, `CLAUDE.md` (symlink), `doc/{ARCHITECTURE,REQUIREMENTS[,COMPLIANCE]}.md` |
| Root | `doc/REQUIREMENTS.md`, `PROGRESS.md`, `README.md` badge block, `doc/COMPLIANCE.md` (sibling pin + dialect standards) |
| Interop | `interop-tests/{AGENTS.md,CLAUDE.md,pom.xml}`, `doc/ci-groups.md`, `doc/COMPATIBILITY.md` |
| Coverage ledger | `doc/plans/coverage/WIP_COVERAGE.md` |
| Effort tracking | `doc/plans/unify_0_2_0-WIP.md` |

## 5. Working rules

1. Evidence gate: counts/floors/interop results only from fresh runs.
2. Current-state docs hold no dates/run narratives; history → `doc/REQUIREMENTS.md`.
3. `CLAUDE.md` is a symlink, never a copy.
4. No mixed-scope commits; every commit updates root `doc/REQUIREMENTS.md`
   (summary + REFERENCES) and affected module entries.
5. **Never `git push`** — inform the owner and wait.
6. Sibling pins stay at 0.2.0-SNAPSHOT from `master`/`unify_0_2_0`; a pin
   change is a decision logged in WIP.md.
7. After Phase 7, WIP.md is frozen (history → REQUIREMENTS.md / PROGRESS.md).
