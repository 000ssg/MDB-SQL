# mdb-sql-demos

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 0](https://img.shields.io/badge/tests-0-lightgrey)
![License MIT](https://img.shields.io/badge/license-MIT-green)

Usage examples and scenario demonstrations for MDB-SQL (`DemoRunner`): SQL
bridge, PostgreSQL wire server, and NoSQL bridge walkthroughs. Reference
material — the module is not published.

## Running

```bash
./gradlew :mdb-sql-demos:runDemos
```

The demos require the sibling artifacts (`ssg:mdb-*`, `ssg:pex-*` at the
pinned versions) in the local Maven repository — see the root README's
Prerequisites.

## Scope

- **Both reactors, not published** — in the Maven and Gradle reactors
  (dual-reactor consistency); excluded from publishing
  (`nonPublishedProjects` in root `build.gradle.kts`).
- **No tests** — demos are run, not verified. They double as living API
  documentation: keep them compiling against the current bridge API.
