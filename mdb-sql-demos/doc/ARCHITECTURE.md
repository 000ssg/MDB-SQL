# mdb-sql-demos — Architecture

## Purpose

Usage examples and scenario demonstrations for MDB-SQL (`DemoRunner` plus one
scenario class each for temp tables, OLAP operations, the PG wire protocol
server, upsert, dialect comparison, and the NoSQL bridge). The module exists
so example code is compiled in both reactors against the current bridge API;
it is reference material, not a library, and is not a dependency of any other
module.

```mermaid
graph TD
    DEMO[mdb-sql-demos<br/>DemoRunner + scenario classes]
    BRIDGE[mdb-sql-bridge]
    SERVER[mdb-sql-server-impl]
    NOSQL[mdb-nosql-bridge]

    DEMO --> BRIDGE
    DEMO --> SERVER
    DEMO --> NOSQL
```

## Scope Decisions

- **Both reactors, not published** — the module is in the Maven and Gradle
  reactors (dual-reactor consistency) but excluded from publishing
  (`nonPublishedProjects` in root `build.gradle.kts`; the module pom has no
  distribution configuration).
- **No tests, out of the coverage gate** — demos are run, not verified:
  `./gradlew :mdb-sql-demos:runDemos` (or `runAllDemos`) executes the
  `DemoRunner` scenario set. The coverage gate excludes the module from
  instrumentation and the floor computation.
- **Living API documentation** — the demos must keep compiling against the
  current bridge API; a public API change that breaks a demo is a signal to
  update the demo in the same commit.
