# mdb-sql-interop-tests — Architecture

## Purpose

Opt-in interoperability cells for the MDB-SQL bridge: they validate the full
PEX → MDB-SQL → MDB pipeline (and back) against the installed sibling
reference artifacts, in-process, with no external services. The module is a
test-only consumer of `mdb-sql-bridge` plus the `ssg:mdb` / `ssg:pex` APIs
the cells touch directly.

```mermaid
graph TD
    INTEROP[mdb-sql-interop-tests<br/>cells, @Tag(interop-sql)]
    BRIDGE[mdb-sql-bridge]
    PEX[ssg:pex 0.2.0-SNAPSHOT<br/>parser + dialect engines + result types]
    MDB[ssg:mdb 0.2.0-SNAPSHOT<br/>FragmentStore + descriptor store]

    INTEROP --> BRIDGE
    INTEROP --> PEX
    INTEROP --> MDB
    BRIDGE --> PEX
    BRIDGE --> MDB
```

## Cell Design

| Cell | Class | What it pins |
|------|-------|--------------|
| Bridge round-trip | `BridgeRoundTripInteropTest` | UPDATE/DELETE semantics, JOIN, filtered COUNT through the dialect engine — the round-trip coverage that complements the in-build smoke test |
| Multi-dialect | `MultiDialectInteropTest` | one schema / DML / aggregates / JOIN executed through all four dialect engines (`POSTGRESQL`, `MYSQL`, `ORACLE`, `MSSQL`) |
| OLAP / mixed | `OlapInteropTest` | window functions, CTEs, and the mixed engine variant sharing one `FragmentStore` |

- **In-process only** — every cell builds its engine through
  `DialectEngineFactory` on an `InMemoryFragmentStore` +
  `FileTableDescriptorStore` (`@TempDir`). The wire protocol is covered
  in-build by `mdb-sql-integration` (`PgWireProtocolTest`,
  `NetworkTransportTest`) and is intentionally not duplicated here.
- **Opt-in gating** — Gradle: `compileTestJava`/`Test` enabled only with
  `-PskipInteropTests=false`; Maven: surefire `skipInteropTests=true`
  by default. The gating is in the module's own build files, so the module
  can be excluded from a plain build without touching the root scripts.
- **Group filtering** — cells are JUnit `@Tag("interop-sql")`;
  `-Pinterop.group` / `-Dinterop.group` map to the tag filter
  ([doc/ci-groups.md](../../doc/ci-groups.md)).

## Scope Decisions

- **Test-only, not published** — no `src/main`; `Jar` disabled (Gradle),
  install/deploy skipped (Maven), in `nonPublishedProjects`. Out of the
  coverage gate like the other test-only modules (no production classes →
  skipped with a log line).
- **One cell set, one group** — `interop-sql` runs with no services, so the
  `run-interop` CI job needs only the sibling-install steps (unlike RWAMP's
  Docker-backed `interop-wamp` group).
