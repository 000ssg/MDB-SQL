# mdb-sql-demos — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 1 — module doc tier (2026-12-31)

### Changes
- Module doc tier added: `AGENTS.md` + `CLAUDE.md` symlink + NEW `README.md`
  (the module had none) + the README badge block, as part of the
  unify_0_2_0 discipline cloning (doc/plans/unify_0_2_0-PLAN.md). The
  structural record of Phase 1 is in the root `doc/REQUIREMENTS.md` entry.

## Commit: unify_0_2_0 Phase 2 — reactor + PEX dialect topology (2026-12-31)

### Changes
- Module joined the Maven reactor: NEW `pom.xml` (deps mirrored 1:1 from the
  Gradle build) so both reactors list the same 7-module set; still excluded
  from publishing in both.
- D-5: concrete `pex-sql-dialect-{postgresql,mysql,oracle,mssql}` and
  `pex-nosql-dialect-{mongodb,cassandra}` artifacts added alongside the
  shared dialect artifacts — the upgraded PEX no longer registers dialects
  from the shared artifacts alone.

## Commit: unify_0_2_0 Phase 4 — doc tier completion & coverage policy (2026-12-31)

### Changes
- `doc/` tier completed: NEW `doc/ARCHITECTURE.md` + this `doc/REQUIREMENTS.md`
  (the module doc tier is now the full standard set — the demos exception is
  only `doc/COMPLIANCE.md` and tests).
- Coverage policy: out of scope for the coverage floor (usage examples, no
  tests); the gate excludes the module from instrumentation and the floor
  computation. Ledger: doc/plans/coverage/WIP_COVERAGE.md.
