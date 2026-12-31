# PROGRESS — unify_0_2_0

Live status of the unify_0_2_0 effort. FROZEN after Phase 7; history lives
in `doc/REQUIREMENTS.md`.

## Phase status

- [x] Phase 0: branch `unify_0_2_0` + plan + WIP
- [x] Phase 1: structure & docs
- [ ] Phase 2: build & deps (siblings from the upgraded PEX/MDB unify branches)
- [ ] Phase 3: coverage policy (Gradle real gate, 80 % floors)
- [ ] Phase 4: testing (badges = fresh counts, run-set consistency, timing pins)
- [ ] Phase 5: interop (opt-in `interop-tests` module — PEX↔MDB↔MDB-SQL, doc/ci-groups.md, doc/COMPATIBILITY.md)
- [ ] Phase 6: CI (ci.yml re-shape; release.yml + publish-hotfix.yml verified current)
- [ ] Phase 7: final verification + docs sync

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
