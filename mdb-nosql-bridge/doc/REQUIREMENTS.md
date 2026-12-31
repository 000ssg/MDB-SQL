# mdb-nosql-bridge — Requirements

Append-only, commit-based history. Current state lives in [README.md](../README.md)
and [doc/ARCHITECTURE.md](ARCHITECTURE.md).

---

## Commit: unify_0_2_0 Phase 1 — module doc tier (2026-12-31)

### Changes
- Module doc tier added (AGENTS.md + CLAUDE.md symlink + doc/REQUIREMENTS.md
  + doc/ARCHITECTURE.md) as part of the unify_0_2_0 discipline cloning
  (doc/plans/unify_0_2_0-PLAN.md). Prior to this the module had no doc/ tier.

## Commit: unify_0_2_0 Phase 2 — PEX dialect topology (D-5) (2026-12-31)

### Changes
- Concrete `pex-nosql-dialect-{mongodb,cassandra}` artifacts added alongside
  the shared `pex-nosql-dialects` (both reactors — pom and Gradle build) —
  the upgraded PEX no longer registers dialects from the shared artifact
  alone.

## Commit: unify_0_2_0 Phase 4 — testing & coverage policy (2026-12-31)

### Changes
- Coverage policy: no in-module tests (the suite lives in
  `mdb-nosql-integration`) — the gate skips the module with a log line.
  Making this module measurable in-module is climb target 3 in the ledger.
  Ledger: doc/plans/coverage/WIP_COVERAGE.md.
