# Interoperability & Compatibility

What the interop suite verifies, against which reference implementations,
and how to keep the docs in sync with the cells.

## Interop matrix

The cells live in `mdb-sql-interop-tests` (opt-in —
[doc/ci-groups.md](ci-groups.md)); the in-build smoke cell lives in
`mdb-sql-bridge`'s `InteroperabilityTest`.

| Cell | Class | PEX side | MDB-SQL side | MDB side |
|------|-------|----------|--------------|----------|
| Smoke (in-build) | `InteroperabilityTest` (bridge) | parser + `QueryResult` | `MdbDialectDatabase` (OLTP) | `InMemoryFragmentStore` + `FileTableDescriptorStore` |
| Bridge round-trip | `BridgeRoundTripInteropTest` | parser + `QueryResult` | `MdbDialectDatabase` (OLTP): UPDATE/DELETE, JOIN, filtered COUNT | same |
| Multi-dialect | `MultiDialectInteropTest` | the four SQL dialect engines + grammars | per-dialect engine registration via `DialectEngineFactory.oltp` (DDL/DML, aggregates, JOIN × `POSTGRESQL`/`MYSQL`/`ORACLE`/`MSSQL`) | same storage per dialect |
| OLAP / mixed | `OlapInteropTest` | OLAP engine (window functions, CTEs) | `OlapMdbDatabase` / `MdbEngineSet` (mixed) | shared `FragmentStore` |

Wire-protocol compatibility (PG wire v3) is covered in-build by
`mdb-sql-integration` (`PgWireProtocolTest`, `NetworkTransportTest`) and is
not duplicated in the interop module.

## Reference implementations

No Docker, no external services: the reference implementations are the
sibling projects themselves — `ssg:pex` and `ssg:mdb` at `0.2.0-SNAPSHOT`
(mavenLocal first, GitHub Packages fallback; pin policy in root
`AGENTS.md` → Build System Consistency). CI installs them from their
`master` branches before every CI job (merge-order note in the ci.yml
header); locally, publish them with `./gradlew publishToMavenLocal` (or
rely on the GitHub Packages fallback).

## Doc sync rule

Adding, removing, or changing a cell (test class or method in
`mdb-sql-interop-tests`, or the in-build smoke test) requires, in the same
commit:

1. `doc/COMPATIBILITY.md` — the matrix row for the cell
2. `doc/ci-groups.md` — the group table, if the group's test set changes
3. `mdb-sql-interop-tests/doc/REQUIREMENTS.md` — the module entry
   (ownership rule: a change to a submodule updates THAT submodule's
   doc/REQUIREMENTS.md)

History of interop changes lives in the REQUIREMENTS documents; this file
describes the current matrix only.
